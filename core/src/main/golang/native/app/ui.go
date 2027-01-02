package app

import (
	"slices"
	"sync"
)

var (
	uiConfigMu         sync.RWMutex
	uiSubtitlePattern  string
	proxyProviderNames []string
)

func ApplyUiConfig(pattern string, proxyProviders []string) {
	uiConfigMu.Lock()
	uiSubtitlePattern = pattern
	proxyProviderNames = slices.Clone(proxyProviders)
	uiConfigMu.Unlock()
}

func UiConfig() (string, []string) {
	uiConfigMu.RLock()
	pattern := uiSubtitlePattern
	providers := slices.Clone(proxyProviderNames)
	uiConfigMu.RUnlock()
	if providers == nil {
		providers = []string{}
	}
	return pattern, providers
}
