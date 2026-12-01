#!/usr/bin/env bash
# 定期检查上游 vernesong/mihomo Alpha 是否有新提交（方案 A：仅检查并建 Issue 提醒，不自动合入）
set -euo pipefail

export PATH="/opt/homebrew/bin:/usr/local/bin:$PATH"
REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
STATE_FILE="$REPO_ROOT/.upstream-kernel-last-seen"
TARGET_REPO="0x1233333/ClashMetaForAndroid"
UPSTREAM_REPO="vernesong/mihomo"
BRANCH="Alpha"

LATEST_SHA=$(gh api "repos/${UPSTREAM_REPO}/commits/${BRANCH}" --jq '.sha')
LATEST_SHORT="${LATEST_SHA:0:8}"
LATEST_DATE=$(gh api "repos/${UPSTREAM_REPO}/commits/${BRANCH}" --jq '.commit.committer.date')

LAST_SEEN=""
if [ -f "$STATE_FILE" ]; then
  LAST_SEEN=$(cat "$STATE_FILE")
fi

if [ "$LATEST_SHA" = "$LAST_SEEN" ]; then
  echo "上游 ${UPSTREAM_REPO}@${BRANCH} 无新提交（当前 ${LATEST_SHORT}）。"
  exit 0
fi

SUMMARY=$(gh api "repos/${UPSTREAM_REPO}/commits?sha=${BRANCH}&per_page=8" \
  --jq '.[] | "- `\(.sha[0:8])` (\(.commit.committer.date)) \(.commit.message | split("\n")[0])"')

SMART_SUMMARY=$(gh api "repos/${UPSTREAM_REPO}/commits?sha=${BRANCH}&path=adapter/outboundgroup/smart.go&per_page=5" \
  --jq '.[] | "- `\(.sha[0:8])` (\(.commit.committer.date)) \(.commit.message | split("\n")[0])"')

echo "$LATEST_SHA" > "$STATE_FILE"

if [ -z "$LAST_SEEN" ]; then
  echo "首次初始化基线：已记录上游 ${UPSTREAM_REPO}@${BRANCH} = ${LATEST_SHORT}（${LATEST_DATE}）。"
  exit 0
fi

gh issue create \
  --repo "$TARGET_REPO" \
  --label "待分诊" \
  --title "上游内核更新提醒：vernesong/mihomo@${LATEST_SHORT} (${LATEST_DATE:0:10})" \
  --body "## 上游最新提交（\`${UPSTREAM_REPO}@${BRANCH}\`）
上次记录：\`${LAST_SEEN:0:8}\` → 最新：\`${LATEST_SHORT}\`

### 最近提交
${SUMMARY}

### \`smart.go\` 相关最近提交
${SMART_SUMMARY}

> 本 Issue 由 \`scripts/check_upstream_kernel.sh\` 自动生成（方案 A：仅提醒不自动合入）。确认需要跟进后再人工评审并本地编译发版。"

echo "已创建上游更新提醒 Issue（${LATEST_SHORT}）。"
