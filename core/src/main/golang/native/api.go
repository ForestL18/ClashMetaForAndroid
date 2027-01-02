package main

//#include "bridge.h"
import "C"

import (
	"context"
	"time"
	"unsafe"

	"cfa/native/api"
)

const defaultLocalApiTimeout = 15 * time.Second

//export callLocalApi
func callLocalApi(
	method, path C.c_string,
	body unsafe.Pointer,
	bodyLen C.int,
	timeoutMs C.int,
	statusCode *C.int,
	respLen *C.int,
	errOut **C.char,
) unsafe.Pointer {
	m := C.GoString(method)
	p := C.GoString(path)

	var bodyBytes []byte
	if body != nil && bodyLen > 0 {
		bodyBytes = C.GoBytes(body, bodyLen)
	}

	timeout := defaultLocalApiTimeout
	if timeoutMs > 0 {
		timeout = time.Duration(timeoutMs) * time.Millisecond
	}

	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()

	code, data, err := api.Default().Call(ctx, m, p, bodyBytes)
	if err != nil {
		if statusCode != nil {
			*statusCode = 0
		}
		if respLen != nil {
			*respLen = 0
		}
		if errOut != nil {
			*errOut = C.CString(err.Error())
		}
		return nil
	}

	if errOut != nil {
		*errOut = nil
	}
	if statusCode != nil {
		*statusCode = C.int(code)
	}
	if respLen != nil {
		*respLen = C.int(len(data))
	}
	if len(data) == 0 {
		return nil
	}
	return C.CBytes(data)
}

//export subscribeLocalApi
func subscribeLocalApi(
	method, path C.c_string,
	body unsafe.Pointer,
	bodyLen C.int,
	callback unsafe.Pointer,
	errOut **C.char,
) C.int64_t {
	m := C.GoString(method)
	p := C.GoString(path)

	var bodyBytes []byte
	if body != nil && bodyLen > 0 {
		bodyBytes = C.GoBytes(body, bodyLen)
	}

	id, err := api.Default().Subscribe(
		m,
		p,
		bodyBytes,
		func(status int, data []byte) bool {
			var ptr unsafe.Pointer
			if len(data) > 0 {
				ptr = C.CBytes(data)
			}
			return C.local_api_event(callback, C.int(status), ptr, C.int(len(data))) != 0
		},
		func() {
			C.local_api_closed(callback)
			C.release_object(callback)
		},
	)
	if err != nil {
		if errOut != nil {
			*errOut = C.CString(err.Error())
		}
		return 0
	}

	if errOut != nil {
		*errOut = nil
	}
	return C.int64_t(id)
}

//export unsubscribeLocalApi
func unsubscribeLocalApi(id C.int64_t) {
	api.Default().Unsubscribe(int64(id))
}
