# Upstream synchronization and rollback

## Current divergence

The GitHub fork branches were compared directly:

- `zavorateam/yabslushal:master` is 221 commits behind and 19 commits ahead of `ssalggnikool/Navic:master`.
- The local integration branch inspected on 2026-12-05 is 221 commits behind and 41 commits ahead of upstream.
- The local integration checkout also has an unfinished merge and extensive staged/unstaged changes. The automation deliberately starts from the remote `master`, so it does not modify that checkout or its merge state.

The 221 commits are an upstream history delta, not 221 independent patches that can be assumed conflict-free. Git performs a three-way merge and reports conflicts; CI then verifies the resulting tree.

## Daily upstream sync

`.github/workflows/upstream-sync.yml` runs daily at 06:17 UTC and can also be started manually. It fetches `ssalggnikool/Navic:master` and processes the backlog in two passes.

1. It selects upstream-only, non-merge commits whose changed paths pass the risk filter, then cherry-picks them in upstream order into `automation/upstream-safe-sync`. The branch becomes a PR and receives an explicit Android CI run. A passing run enables auto-merge. If a safe batch is still open, later scheduled runs wait for it.
2. After the safe batch merges, a later run processes the remaining history through `automation/upstream-sync`, using a real merge commit. Protected changes and commits that could not be cherry-pick cleanly stay in this PR for manual review.

- A cherry-pick conflict is skipped in the safe batch and left for the full merge.
- A full merge conflict stops the sync and creates or updates an issue listing the conflicting paths.
- Patch-equivalent commits already represented in the fork are skipped.
- The workflow never pushes directly to `master` and does not rewrite either history.

## Automatic merge policy

GitHub auto-merge is enabled. The `master` branch requires the `Android` status check, requires the branch to be up to date, enforces protection for administrators, requires review conversations to be resolved, and blocks force-pushes and branch deletion.

After a successful Build workflow run, `.github/workflows/auto-merge.yml` checks the PR branch and exact head SHA. It enables merge-commit auto-merge only for:

- `automation/upstream-safe-sync` when every changed path passes the risk filter;
- `automation/rollback-*` after the rollback branch's Android CI succeeds.

The full `automation/upstream-sync` PR is always held for manual review because it contains the remaining protected or dependent changes.

Upstream PRs remain manual-review items when they touch Gradle/build configuration, dependencies, Android manifests, GitHub workflows, vendor/native code, network/TLS, authentication, server adapters, playback, downloads, synchronization, Room/database/DAO code, or migrations. A passing CI is necessary but does not replace review for these paths.

The Android workflow runs for every PR; path filters are intentionally absent so a documentation-only or workflow-only PR cannot leave a required check permanently pending.

## CI failure and rollback

A failed PR check blocks merge automatically. Nothing has reached `master`, so no rollback is needed.

If a push to `master` fails in Android lint, unit tests, or APK build, `.github/workflows/auto-rollback.yml` retries the failed jobs once. If the second attempt fails in one of those application verification/build steps and `master` still points at the failing SHA, it creates a revert PR. Merge commits are reverted with their first parent as the mainline. The revert PR receives the required Android CI and can auto-merge only after it passes.

Infrastructure failures outside lint/tests/build do not trigger a code revert. If `master` has advanced or the revert conflicts, the workflow stops and opens an issue for manual handling.

## Android release limitation

The current release workflow builds artifacts and creates a **draft GitHub Release**. Release signing secrets are available only on version-tag pushes; pull-request and upstream-sync builds do not receive them. It does not deploy to Google Play, F-Droid, or installed devices, and it has no production health-check signal. A failed draft build is not published. An already installed Android APK cannot be remotely downgraded by GitHub Actions; a user-facing recovery requires a higher-versionCode hotfix release or a store-managed staged rollout/rollback mechanism.

For that reason, the automated rollback above restores the source branch after a confirmed master CI regression. It does not claim to roll back APKs already installed on phones.

## Required repository settings

The following settings are applied to `master`:

- required status check: `Android`;
- strict required checks (branch must be up to date);
- protection enforced for administrators;
- resolved review conversations required;
- force-pushes and branch deletion disabled;
- GitHub auto-merge enabled;
- automatic deletion of merged PR branches enabled;
- update branches enabled.

No mandatory approval count is configured, so a single-maintainer repository can still use CI-gated auto-merge. The path filter provides the manual review boundary for high-risk changes.
