#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
root=$(pwd -P)
bash scripts/build-mac.sh
binary="$root/dist/BOOX Review.app/Contents/MacOS/boox-bridge"
command_link="$HOME/.local/bin/boox-bridge"
codex_home="${CODEX_HOME:-$HOME/.codex}"
mkdir -p "$HOME/.local/bin" "$codex_home/prompts" "$codex_home/skills/send-to-boox/agents"
if [[ ! -e "$command_link" && ! -L "$command_link" ]]; then
  ln -s "$binary" "$command_link"
elif [[ ! -L "$command_link" || "$(readlink "$command_link")" != "$binary" ]]; then
  echo "An existing boox-bridge command points elsewhere: $command_link" >&2
  exit 1
fi
install -m 644 codex/prompts/send-to-boox.md "$codex_home/prompts/send-to-boox.md"
install -m 644 codex/skills/send-to-boox/SKILL.md "$codex_home/skills/send-to-boox/SKILL.md"
install -m 644 codex/skills/send-to-boox/agents/openai.yaml "$codex_home/skills/send-to-boox/agents/openai.yaml"
"$binary" start
