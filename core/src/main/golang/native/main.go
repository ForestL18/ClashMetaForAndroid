package main

/*
#cgo LDFLAGS: -llog

#include "bridge.h"
*/
import "C"

import (
	"context"
	"runtime"
	"runtime/debug"
	"time"

	"cfa/native/api"
	"cfa/native/config"
	"cfa/native/delegate"

	"github.com/forestl18/mihomo/component/resolver"
	"github.com/forestl18/mihomo/log"
	"github.com/forestl18/mihomo/tunnel/statistic"
)

func main() {
	panic("Stub!")
}

//export coreInit
func coreInit(home, versionName, gitVersion C.c_string, sdkVersion C.int) {
	h := C.GoString(home)
	v := C.GoString(versionName)
	g := C.GoString(gitVersion)
	s := int(sdkVersion)

	delegate.Init(h, v, g, s)

	reset()
}

//export reset
func reset() {
	resolver.StoreFakePoolState()
	config.LoadDefault()
	statistic.DefaultManager.ResetStatistic()

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	_, _, _ = api.Default().Call(ctx, "DELETE", "/connections", nil)

	runtime.GC()
	debug.FreeOSMemory()
}

//export forceGc
func forceGc() {
	go func() {
		log.Infoln("[APP] request force GC")

		runtime.GC()
		debug.FreeOSMemory()
	}()
}
