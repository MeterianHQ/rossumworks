#!/bin/bash
# Test double of a claude with a login in a container without the FAKE_CLAUDE_* variables.
if [ "$1" = auth ] && [ "$2" = status ]; then
  echo '{"loggedIn": true, "authMethod": "claude.ai"}'
  exit 0
fi
export FAKE_CLAUDE_ARGUMENTS=/dev/null
export FAKE_CLAUDE_ENVIRONMENT=/dev/null
export FAKE_CLAUDE_STREAM=/opt/stream/success.jsonl
exec /usr/local/bin/fake-claude "$@"
