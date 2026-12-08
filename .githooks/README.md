# Git hooks

`commit-msg` rejects a commit message that contains `claude`, `anthropic`, `codex`, `openai`, `co-authored-by` or `generated with` (any case). Every team member enables the hooks once per clone:

```sh
git config core.hooksPath .githooks
```

Check it: `git commit --allow-empty -m "test Co-Authored-By: x"` must fail with `commit-msg: rejected`. The same check runs in CI on every pull request, so a commit made without the hook is still caught.
