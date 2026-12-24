# Alliance-Sky Peanuts Native (`sky-perf`)

Performance-focused branch based on `peanuts-native` `0.2.2.1` (`f96bf82a`), kept clean and rebase-friendly against `igawa6/peanuts-native` (`main` / `dev`).

## Branch Rules
- **Never commit directly to `main`.** Keep `main` tracking upstream `igawa6/peanuts-native`.
- **Keep all fork documentation inside `sky-docs/`.** Avoid editing `peanuts-docs/` unless part of a cherry-picked upstreamable commit.
- **Evidence-based changes only.** Record every carried patch, audit finding, and env override in `sky-docs/UPSTREAM_SYNC.md` and `sky-docs/AUDIT_LOG.md`.
- **Default concurrency (OnePlus 13R, 12 GB):** `DM_REWRITE_J=7`, `J=7`, `pack_android.py -j 7 -J 7`, `DMSH_VK_PROCS=7`.

## Files
- `sky-docs/UPSTREAM_SYNC.md` — Upstream base commit, carried patch ledger, and sync/rebase procedure.
- `sky-docs/AUDIT_LOG.md` — Verified commit audits, regression root causes, and `env.txt` tuning notes.
- `sky-docs/Rejected.md` — Rejected/dropped optimization and fix candidates with verified root causes.
- `sky-docs/RELEASING.md` — Peanuts Dev release workflow, in-app updates, upstream build-kit pinning, and automated plain-English release notes.
- `sky-docs/RELEASE_NOTES.md` — Optional manual plain-English release notes override.
- `sky-docs/gen_release_notes.py` — Automated plain-English release notes generator (`New:` / `Fix:` / `Notes:` commit trailers).
