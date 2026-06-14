# PlayerBack Agent Notes

Living scratch file for agent context. Review this at the start of relevant tasks and update it when the user states preferences, when project structure changes, or when useful architectural notes emerge.

Do not treat this as user-facing documentation unless the user asks for that.

## How the user likes to work

- **Version bumps:** When asked to bump the version, update `app/build.gradle.kts` (`versionCode`, `versionName`) and follow the release workflow below.
- **Release notes format:** Write release notes in a Google Play Console-friendly plain-text format (short lines/bullets, minimal markup) so they can be pasted directly.
- **Version bump commits:** When creating a version-bump commit, include release notes in the commit body.
- **Commits:** Write clear commit messages (subject + short body explaining why). Only create commits when explicitly asked. On this machine, follow **Git commits (Windows)** below — do not retry failed `git commit` patterns.
- **README maintenance:** Keep `README.md` accurate for GitHub visitors. When adding or changing user-facing behavior, update README in the same change (or immediately after).
- **Scope:** Prefer focused changes; match existing code style and conventions.
- **This file:** Keep durable notes here about preferences, project layout, and code structure so future sessions stay consistent.
- **Signed releases:** Play upload requires gitignored `keystore.properties` (see `keystore.properties.example`). **`bundleRelease`** (signed AAB + artifacts) → `app/release/`. **`assembleRelease`** builds an unsigned release APK when no keystore is present; signs automatically when `keystore.properties` exists. Release builds use R8 and NDK debug symbols.

### Git commits (Windows)

This repo is on **Windows PowerShell** with **Git 2.30.1** (`C:\Program Files\Git\cmd\git.exe`). Shell and tooling quirks cause failed commits if you use the usual Linux/bash recipes.

**Shell**

- Chain commands with `;`, not `&&` (older PowerShell).
- `Set-Location` to the repo root once per command block.

**Commit command (use this every time)**

1. `git status`, `git diff`, `git log` (parallel is fine) — review before committing.
2. `git add` only the intended paths.
3. Write the message to `.git/COMMIT_MSG_TMP` (subject line, blank line, body). Keep it under `.git/` so it is not staged.
4. Commit with the **full git path** and **`-F`**, not `-m`:

```powershell
Set-Location "g:\data\jasmuth\Documents\GitHub\playerback"
& 'C:\Program Files\Git\cmd\git.exe' add <paths>
& 'C:\Program Files\Git\cmd\git.exe' commit -F .git/COMMIT_MSG_TMP
Remove-Item .git/COMMIT_MSG_TMP -ErrorAction SilentlyContinue
& 'C:\Program Files\Git\cmd\git.exe' status
```

**Do not use (they failed here)**

- `git commit -m "..."` / multiple `-m` — errors with `unknown option 'trailer'` (wrapper vs. Git 2.30).
- Bash-style `git commit -m "$(cat <<'EOF' ... EOF)"` — not PowerShell.
- Bare `git commit` without `C:\Program Files\Git\cmd\git.exe` if the trailer error appears.

**Do not** run `git config`, `--no-verify`, or other workarounds unless the user asks.

## Project layout

Standard single-module Android app.

| Path | Purpose |
|------|---------|
| `app/build.gradle.kts` | App config, `versionCode`, `versionName` |
| `app/src/main/AndroidManifest.xml` | `MainActivity` launcher |
| `app/src/main/java/skelterjohn/playerback/` | App Kotlin source |
| `app/src/main/java/skelterjohn/playerback/ui/theme/` | Compose Material theme scaffolding |
| `app/src/main/res/` | Drawables, mipmaps, strings, XML themes |
| `gradle/libs.versions.toml` | Version catalog for dependencies |

Tech stack: Kotlin, Jetpack Compose, Material 3, Gradle Kotlin DSL.

## Release + version bump

Applies when the user asks to "bump the version" or requests release notes.

### Source of truth

- Version values live in `app/build.gradle.kts`:
  - `versionCode`
  - `versionName` (semantic version: `MAJOR.MINOR.PATCH`)

### Required workflow

1. Locate the most recent **version bump commit** in git history.
2. Collect all commits from after that commit up to `HEAD`.
3. Review and summarize those commits as release notes.
4. Determine semantic version bump:
   - Bump `MAJOR` only when the user explicitly instructs it.
   - Otherwise bump `MINOR` when new features were added.
   - Otherwise bump `PATCH` when changes are fixes only.
5. Update `app/build.gradle.kts`:
   - Increment `versionName` according to the chosen bump.
   - Increment `versionCode` by 1 for each release bump.
6. **Git tag** (required on every version bump):
   - After the version-bump commit exists, create an annotated tag `v<versionName>` on that commit.
7. Return old/new version info and release notes summary.

### Safety rules

- Do not bump major without explicit user instruction.
- Do not create a git commit unless the user explicitly asks for one.
- Do not push tags or commits unless the user explicitly asks.
