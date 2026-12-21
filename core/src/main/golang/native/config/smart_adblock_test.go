package config

import (
	"testing"

	"github.com/metacubex/mihomo/config"
)

func TestPatchSmartAdBlock(t *testing.T) {
	cfg := &config.RawConfig{
		Rule: []string{"MATCH,PROXY"},
	}

	if err := patchSmartAdBlock(cfg, ""); err != nil {
		t.Fatalf("patchSmartAdBlock returned error: %v", err)
	}

	p, ok := cfg.RuleProvider[smartAdBlockProvider]
	if !ok {
		t.Fatalf("expected rule-provider %q to be injected", smartAdBlockProvider)
	}
	if p["format"] != "mrs" || p["behavior"] != "domain" {
		t.Fatalf("unexpected provider config: %+v", p)
	}
	if len(cfg.Rule) != 2 || cfg.Rule[0] != smartAdBlockRule {
		t.Fatalf("expected %q prepended to rules, got %+v", smartAdBlockRule, cfg.Rule)
	}

	// 幂等性验证：重复调用不重复插入规则
	if err := patchSmartAdBlock(cfg, ""); err != nil {
		t.Fatalf("second patchSmartAdBlock returned error: %v", err)
	}
	if len(cfg.Rule) != 2 {
		t.Fatalf("expected idempotent rule count 2, got %d (%+v)", len(cfg.Rule), cfg.Rule)
	}
}
