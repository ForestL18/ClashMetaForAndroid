package api

import (
	"context"
	"errors"
	"sync"
	"sync/atomic"

	"github.com/forestl18/mihomo/hub/route"
)

// EventFunc handles one streamed event from LocalClient.Subscribe.
// Returning false stops the subscription after the callback returns.
type EventFunc func(status int, data []byte) bool

// ClosedFunc is invoked at most once when a subscription stops and all
// in-flight EventFunc calls have returned.
type ClosedFunc func()

type Manager struct {
	client *route.LocalClient
	mu     sync.Mutex
	nextID atomic.Int64
	subs   map[int64]*subscription
}

type subscription struct {
	manager  *Manager
	id       int64
	mu       sync.Mutex
	stop     func()
	onEvent  EventFunc
	onClosed ClosedFunc
	inFlight int
	closed   bool
	finished bool
}

var (
	defaultOnce    sync.Once
	defaultManager *Manager
)

// Default returns the process-wide LocalClient manager configured for embed mode.
func Default() *Manager {
	defaultOnce.Do(func() {
		route.SetEmbedMode(true)
		defaultManager = NewManager(route.NewLocalClient())
	})
	return defaultManager
}

func NewManager(client *route.LocalClient) *Manager {
	return &Manager{
		client: client,
		subs:   make(map[int64]*subscription),
	}
}

func (m *Manager) Call(ctx context.Context, method, path string, body []byte) (int, []byte, error) {
	return m.client.Call(ctx, method, path, body)
}

func (m *Manager) Subscribe(method, path string, body []byte, onEvent EventFunc, onClosed ClosedFunc) (int64, error) {
	if onEvent == nil {
		return 0, errors.New("nil subscription callback")
	}

	id := m.nextID.Add(1)
	sub := &subscription{
		manager:  m,
		id:       id,
		onEvent:  onEvent,
		onClosed: onClosed,
	}

	sub.mu.Lock()
	m.mu.Lock()
	m.subs[id] = sub
	m.mu.Unlock()

	stop, err := m.client.Subscribe(context.Background(), method, path, body, sub.handleEvent)
	if err != nil {
		m.remove(id)
		sub.closed = true
		sub.finished = true
		sub.onEvent = nil
		sub.onClosed = nil
		sub.mu.Unlock()
		return 0, err
	}

	sub.stop = stop
	sub.mu.Unlock()
	return id, nil
}

func (m *Manager) Unsubscribe(id int64) {
	sub := m.remove(id)
	if sub == nil {
		return
	}
	sub.close()
}

func (m *Manager) remove(id int64) *subscription {
	m.mu.Lock()
	sub := m.subs[id]
	delete(m.subs, id)
	m.mu.Unlock()
	return sub
}

func (s *subscription) handleEvent(status int, data []byte) {
	s.mu.Lock()
	if s.closed {
		s.mu.Unlock()
		return
	}
	s.inFlight++
	fn := s.onEvent
	s.mu.Unlock()

	keepGoing := false
	if fn != nil {
		keepGoing = fn(status, data)
	}

	var stopFn func()
	var closedFn ClosedFunc

	s.mu.Lock()
	s.inFlight--
	if !keepGoing || status < 200 || status >= 300 {
		s.closed = true
	}
	if s.closed {
		stopFn = s.stop
		s.stop = nil
	}
	if s.closed && s.inFlight == 0 && !s.finished {
		s.finished = true
		closedFn = s.onClosed
		s.onClosed = nil
		s.onEvent = nil
	}
	s.mu.Unlock()

	if stopFn != nil {
		s.manager.remove(s.id)
		stopFn()
	}
	if closedFn != nil {
		closedFn()
	}
}

func (s *subscription) close() {
	var stopFn func()
	var closedFn ClosedFunc

	s.mu.Lock()
	s.closed = true
	stopFn = s.stop
	s.stop = nil
	if s.inFlight == 0 && !s.finished {
		s.finished = true
		closedFn = s.onClosed
		s.onClosed = nil
		s.onEvent = nil
	}
	s.mu.Unlock()

	if stopFn != nil {
		stopFn()
	}
	if closedFn != nil {
		closedFn()
	}
}
