package api

import (
	"context"
	"encoding/json"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/forestl18/mihomo/config"
	"github.com/forestl18/mihomo/hub"
	"github.com/forestl18/mihomo/log"
)

func applyMinimalConfig(t *testing.T, rawYaml string) {
	t.Helper()
	cfg, err := config.Parse([]byte(rawYaml))
	if err != nil {
		t.Fatalf("config.Parse failed: %v", err)
	}
	hub.ApplyConfig(cfg)
}

func TestDefaultCallEndpointsAndEmbedMode(t *testing.T) {
	applyMinimalConfig(t, "")

	m := Default()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()

	// /version
	code, data, err := m.Call(ctx, "GET", "/version", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /version failed: code=%d err=%v body=%s", code, err, string(data))
	}
	var ver struct {
		Version string `json:"version"`
	}
	if err := json.Unmarshal(data, &ver); err != nil {
		t.Fatalf("unmarshal /version: %v", err)
	}

	// /configs
	code, data, err = m.Call(ctx, "GET", "/configs", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /configs failed: code=%d err=%v body=%s", code, err, string(data))
	}
	if !strings.Contains(string(data), `"mode"`) {
		t.Fatalf("unexpected /configs body: %s", string(data))
	}

	// /memory returns immediate non-zero RSS for LocalClient
	start := time.Now()
	code, data, err = m.Call(ctx, "GET", "/memory", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /memory failed: code=%d err=%v body=%s", code, err, string(data))
	}
	if elapsed := time.Since(start); elapsed > 800*time.Millisecond {
		t.Fatalf("GET /memory did not return immediately: elapsed=%v", elapsed)
	}
	var mem struct {
		Inuse uint64 `json:"inuse"`
	}
	if err := json.Unmarshal(data, &mem); err != nil {
		t.Fatalf("unmarshal /memory: %v", err)
	}
	if mem.Inuse == 0 {
		t.Fatalf("expected non-zero RSS inuse for LocalClient, got 0 (body=%s)", string(data))
	}

	// /traffic returns immediately
	start = time.Now()
	code, data, err = m.Call(ctx, "GET", "/traffic", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /traffic failed: code=%d err=%v body=%s", code, err, string(data))
	}
	if elapsed := time.Since(start); elapsed > 800*time.Millisecond {
		t.Fatalf("GET /traffic did not return immediately: elapsed=%v", elapsed)
	}
	if !strings.Contains(string(data), `"upTotal"`) {
		t.Fatalf("unexpected /traffic body: %s", string(data))
	}

	// /rules and PATCH /rules/disable (enabled in embedMode)
	code, data, err = m.Call(ctx, "GET", "/rules", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /rules failed: code=%d err=%v", code, err)
	}
	code, data, err = m.Call(ctx, "PATCH", "/rules/disable", []byte(`{}`))
	if err != nil || code != 204 {
		t.Fatalf("PATCH /rules/disable failed in embed mode: code=%d err=%v body=%s", code, err, string(data))
	}

	// EmbedMode restrictions: PATCH /configs & POST /restart should be disallowed (404/405)
	code, _, err = m.Call(ctx, "PATCH", "/configs", []byte(`{"mode":"direct"}`))
	if err != nil || (code != 404 && code != 405) {
		t.Fatalf("expected PATCH /configs blocked in embed mode, got code=%d err=%v", code, err)
	}
	code, _, err = m.Call(ctx, "POST", "/restart", nil)
	if err != nil || (code != 404 && code != 405) {
		t.Fatalf("expected POST /restart blocked in embed mode, got code=%d err=%v", code, err)
	}

	// /connections, DELETE /connections, and invalid interval -> 400
	code, data, err = m.Call(ctx, "GET", "/connections", nil)
	if err != nil || code != 200 {
		t.Fatalf("GET /connections failed: code=%d err=%v", code, err)
	}
	code, _, err = m.Call(ctx, "DELETE", "/connections", nil)
	if err != nil || code != 204 {
		t.Fatalf("DELETE /connections failed: code=%d err=%v", code, err)
	}
	code, _, err = m.Call(ctx, "GET", "/connections?interval=0", nil)
	if err != nil || code != 400 {
		t.Fatalf("expected HTTP 400 for interval=0, got code=%d err=%v", code, err)
	}
}

func TestSubscribeStreamingEndpoints(t *testing.T) {
	applyMinimalConfig(t, "")
	m := Default()

	t.Run("connections interval streaming", func(t *testing.T) {
		var events atomic.Int32
		var closedCount atomic.Int32
		gotTwo := make(chan struct{}, 1)
		closedCh := make(chan struct{}, 1)

		id, err := m.Subscribe("GET", "/connections?interval=25", nil, func(status int, data []byte) bool {
			if status != 200 || len(data) == 0 {
				t.Errorf("unexpected connections event: status=%d len=%d", status, len(data))
			}
			if events.Add(1) == 2 {
				select {
				case gotTwo <- struct{}{}:
				default:
				}
			}
			return true
		}, func() {
			closedCount.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil || id <= 0 {
			t.Fatalf("Subscribe failed: id=%d err=%v", id, err)
		}

		select {
		case <-gotTwo:
		case <-time.After(2 * time.Second):
			t.Fatalf("timed out waiting for 2 connection snapshots, got %d", events.Load())
		}

		m.Unsubscribe(id)
		m.Unsubscribe(id) // idempotent

		select {
		case <-closedCh:
		case <-time.After(2 * time.Second):
			t.Fatal("timed out waiting for onClosed")
		}
		if c := closedCount.Load(); c != 1 {
			t.Fatalf("expected onClosed once, got %d", c)
		}
	})

	t.Run("traffic and memory immediate first frame", func(t *testing.T) {
		for _, path := range []string{"/traffic", "/memory"} {
			gotFirst := make(chan struct{}, 1)
			closedCh := make(chan struct{}, 1)
			var closedCount atomic.Int32

			id, err := m.Subscribe("GET", path, nil, func(status int, data []byte) bool {
				if status != 200 || len(data) == 0 {
					t.Errorf("%s unexpected status=%d len=%d", path, status, len(data))
				}
				select {
				case gotFirst <- struct{}{}:
				default:
				}
				return true
			}, func() {
				closedCount.Add(1)
				select {
				case closedCh <- struct{}{}:
				default:
				}
			})
			if err != nil {
				t.Fatalf("Subscribe %s failed: %v", path, err)
			}

			select {
			case <-gotFirst:
			case <-time.After(800 * time.Millisecond):
				t.Fatalf("%s did not emit first frame immediately", path)
			}

			m.Unsubscribe(id)
			select {
			case <-closedCh:
			case <-time.After(time.Second):
				t.Fatalf("%s onClosed not called", path)
			}
			if closedCount.Load() != 1 {
				t.Fatalf("%s expected onClosed once, got %d", path, closedCount.Load())
			}
		}
	})

	t.Run("logs streaming and unsubscribe", func(t *testing.T) {
		gotLog := make(chan string, 4)
		closedCh := make(chan struct{}, 1)
		var closedCount atomic.Int32

		id, err := m.Subscribe("GET", "/logs?level=debug", nil, func(status int, data []byte) bool {
			if status == 200 && strings.Contains(string(data), "local-client-log-marker") {
				select {
				case gotLog <- string(data):
				default:
				}
			}
			return true
		}, func() {
			closedCount.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil {
			t.Fatalf("Subscribe /logs failed: %v", err)
		}

		// Give subscriber goroutine a moment to register with log.Subscribe
		deadline := time.Now().Add(2 * time.Second)
		found := false
		for time.Now().Before(deadline) && !found {
			log.Infoln("local-client-log-marker")
			select {
			case <-gotLog:
				found = true
			case <-time.After(30 * time.Millisecond):
			}
		}
		if !found {
			t.Fatal("did not receive emitted log event")
		}

		m.Unsubscribe(id)
		select {
		case <-closedCh:
		case <-time.After(time.Second):
			t.Fatal("/logs onClosed not called")
		}
		if closedCount.Load() != 1 {
			t.Fatalf("expected onClosed once, got %d", closedCount.Load())
		}
	})
}

func TestSubscribeEdgeCasesAndConcurrency(t *testing.T) {
	applyMinimalConfig(t, "")
	m := Default()

	t.Run("invalid path does not invoke onClosed", func(t *testing.T) {
		var closed atomic.Int32
		id, err := m.Subscribe("GET", "relative/path", nil, func(int, []byte) bool {
			return true
		}, func() {
			closed.Add(1)
		})
		if err == nil || id != 0 {
			t.Fatalf("expected error for invalid path, got id=%d err=%v", id, err)
		}
		if closed.Load() != 0 {
			t.Fatalf("expected onClosed not called on error, got %d", closed.Load())
		}
	})

	t.Run("HTTP 400 delivers error event then closes once", func(t *testing.T) {
		var got400 atomic.Int32
		var closed atomic.Int32
		closedCh := make(chan struct{}, 1)

		id, err := m.Subscribe("GET", "/connections?interval=0", nil, func(status int, data []byte) bool {
			if status == 400 {
				got400.Add(1)
			}
			return true
		}, func() {
			closed.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil || id <= 0 {
			t.Fatalf("Subscribe failed: id=%d err=%v", id, err)
		}

		select {
		case <-closedCh:
		case <-time.After(2 * time.Second):
			t.Fatal("timed out waiting for HTTP 400 auto-close")
		}
		if got400.Load() != 1 || closed.Load() != 1 {
			t.Fatalf("expected got400=1 closed=1, got got400=%d closed=%d", got400.Load(), closed.Load())
		}
	})

	t.Run("returning false from onEvent stops and closes once", func(t *testing.T) {
		var events atomic.Int32
		var closed atomic.Int32
		closedCh := make(chan struct{}, 1)

		_, err := m.Subscribe("GET", "/connections?interval=20", nil, func(status int, data []byte) bool {
			events.Add(1)
			return false
		}, func() {
			closed.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil {
			t.Fatalf("Subscribe failed: %v", err)
		}

		select {
		case <-closedCh:
		case <-time.After(2 * time.Second):
			t.Fatal("timed out waiting for stop via return false")
		}
		if events.Load() != 1 || closed.Load() != 1 {
			t.Fatalf("expected events=1 closed=1, got events=%d closed=%d", events.Load(), closed.Load())
		}
	})

	t.Run("reentrant Unsubscribe inside onEvent does not deadlock", func(t *testing.T) {
		var subID atomic.Int64
		var closed atomic.Int32
		closedCh := make(chan struct{}, 1)
		ready := make(chan struct{})

		id, err := m.Subscribe("GET", "/connections?interval=20", nil, func(status int, data []byte) bool {
			<-ready
			m.Unsubscribe(subID.Load())
			return true
		}, func() {
			closed.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil {
			t.Fatalf("Subscribe failed: %v", err)
		}
		subID.Store(id)
		close(ready)

		select {
		case <-closedCh:
		case <-time.After(2 * time.Second):
			t.Fatal("deadlock or timeout on reentrant Unsubscribe")
		}
		if closed.Load() != 1 {
			t.Fatalf("expected closed=1, got %d", closed.Load())
		}
	})

	t.Run("concurrent Unsubscribe from multiple goroutines is race-free", func(t *testing.T) {
		var closed atomic.Int32
		closedCh := make(chan struct{}, 1)

		id, err := m.Subscribe("GET", "/connections?interval=15", nil, func(status int, data []byte) bool {
			time.Sleep(5 * time.Millisecond)
			return true
		}, func() {
			closed.Add(1)
			select {
			case closedCh <- struct{}{}:
			default:
			}
		})
		if err != nil {
			t.Fatalf("Subscribe failed: %v", err)
		}

		var wg sync.WaitGroup
		for i := 0; i < 8; i++ {
			wg.Add(1)
			go func() {
				defer wg.Done()
				m.Unsubscribe(id)
			}()
		}
		wg.Wait()

		select {
		case <-closedCh:
		case <-time.After(2 * time.Second):
			t.Fatal("timed out waiting for concurrent Unsubscribe close")
		}
		if closed.Load() != 1 {
			t.Fatalf("expected closed=1, got %d", closed.Load())
		}
	})
}

func TestPathEscapingSpecialProxyNames(t *testing.T) {
	specialNames := []string{
		"HK/Node 01",
		"100% Fast",
		"Group #1",
		"日本 节点 / 100% #A",
	}

	var b strings.Builder
	b.WriteString("proxy-groups:\n")
	for _, name := range specialNames {
		b.WriteString("  - name: \"")
		b.WriteString(strings.ReplaceAll(name, "\"", "\\\""))
		b.WriteString("\"\n")
		b.WriteString("    type: select\n")
		b.WriteString("    proxies:\n")
		b.WriteString("      - DIRECT\n")
		b.WriteString("      - REJECT\n")
	}
	applyMinimalConfig(t, b.String())

	m := Default()
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()

	for _, name := range specialNames {
		escaped := url.PathEscape(name)
		// Verify GET /proxies/{name}
		code, data, err := m.Call(ctx, "GET", "/proxies/"+escaped, nil)
		if err != nil || code != 200 {
			t.Errorf("GET /proxies/%s (raw=%q) failed: code=%d err=%v body=%s", escaped, name, code, err, string(data))
			continue
		}
		var resp struct {
			Name string `json:"name"`
			Now  string `json:"now"`
		}
		if err := json.Unmarshal(data, &resp); err != nil {
			t.Errorf("unmarshal /proxies/%s: %v", escaped, err)
			continue
		}
		if resp.Name != name {
			t.Errorf("expected proxy name %q, got %q", name, resp.Name)
		}

		// Verify PUT /proxies/{name}
		code, data, err = m.Call(ctx, "PUT", "/proxies/"+escaped, []byte(`{"name":"REJECT"}`))
		if err != nil || code != 204 {
			t.Errorf("PUT /proxies/%s (raw=%q) failed: code=%d err=%v body=%s", escaped, name, code, err, string(data))
		}
	}
}
