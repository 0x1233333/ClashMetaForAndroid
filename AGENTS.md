# Clash Smart for Android

## 发版硬红线（用户明确要求）

1. **禁止未测先推**：任何改动在推送 Telegram 或发布 GitHub Release 之前，**必须先执行测试验证**（单测 + 真实构建产物验证 + 规则/功能可用性检查；有设备/模拟器时须装机实测），确认**零错误**后才允许推送交付。
2. **报错自动建单并闭环修复**：测试过程中一旦出现任何错误，必须**自动创建 GitHub Issue**（标签 `可交由AI处理`）记录错误现场，并继续修复直到测试全部通过、关闭该 Issue 后再推送。
3. **架构演进原则**：脱离上游 `MetaCubeX/ClashMetaForAndroid` 的前端 UI 设计，后续维护以**更新上游内核**为主，前端走独立轻量高颜值路线（先调研出图、确认后再编码）。

## Agent skills

### Issue tracker

GitHub Issues in `0x1233333/ClashMetaForAndroid` via `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

Chinese triage labels (`待分诊`, `待补充信息`, `可交由AI处理`, `需人工决策`, `暂不处理`). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context (`GLOSSARY.md` + `docs/adr/`). See `docs/agents/domain.md`.
