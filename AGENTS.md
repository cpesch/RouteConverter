# AGENTS.md — RouteConverter

RouteConverter = free GPS tool: display, edit, convert routes, tracks, waypoints across 110+ formats. Java Swing desktop app (plus command-line build). File orients contributors (human or AI) in this repo.

Maintainer: **cpesch** (GitHub). License **GNU GPL v2**. Contributions ship under GPL (hence per-file header below).

## Build & test

Java 25, Maven via bundled wrapper:

```sh
# macOS/Linux: java is often not on PATH — activate a JDK 25 first, e.g. sdkman:
source ~/.sdkman/bin/sdkman-init.sh && sdk use java 25   # pin may vary; `ls ~/.sdkman/candidates/java/`

./mvnw --batch-mode verify                 # full build + tests + coverage
./mvnw --batch-mode -pl <module> -am test  # one module (-am pulls sibling deps; add -U after dep changes)

# run the app (build the runnable Linux jar, then launch it):
./mvnw --batch-mode -pl RouteConverterLinux -am package
java -jar RouteConverterLinux/target/RouteConverterLinux.jar

# just want the jar? skip the (flaky, network-dependent) tests with the project's
# OWN properties — plain -DskipTests is IGNORED (surefire binds <skipTests> to
# ${skip.unit.tests}), and -Dmaven.test.skip breaks the build because ~18 modules
# depend on sibling test-jars:
./mvnw --batch-mode -pl RouteConverterLinux -am package \
  -Dskip.unit.tests=true -Dskip.integration.tests=true
```

Integration tests split by Maven profile: `./mvnw -Phermetic-integration-test verify` runs only hermetic ITs (default coverage set). Live-service ITs (`*ServiceIT`, `DownloadManagerIT`, `RemoteRouteIT`, …) need network/credentials, run via `-Pintegration-test` / `-Ptest-all`.

**Excluding a test class: `-Dtest` replaces surefire's includes.** `-Dtest='!FooTest'` not subtract from default set: becomes whole selection, so every class not `FooTest` runs in unit phase, including `*IT`. Pulls sample-dependent ITs (`ConvertIT`, `SplitIT`, …) into `mvn test`; failures look like regressions. Exclude ITs too, allow modules where nothing matches: `-Dtest='!FooTest,!*IT' -Dsurefire.failIfNoSpecifiedTests=false`.

**The build is warning-free and enforced.** `<failOnWarning>true</failOnWarning>` on maven-compiler-plugin (spec 00017 Scope B, PR #268) turns javac warnings into build failures — warning you introduce fails every CI job. Only catches **default-lint** warnings: plain `deprecation` and `unchecked` are javac *notes*, pass alone, so canary built on those compiles green, proves nothing — unless category named explicitly in `<compilerArgs>`. Now true for all four: `rawtypes`, `deprecation`, `fallthrough`, `unchecked` (main sources, reactor-wide; test sources exempt from `rawtypes`). Spec `00018-rawtypes-generics-campaign` closed rawtypes gap (shipped 2026-08-11); issues #215/#222 measured other three clean. `serial` (117) and `this-escape` (57) only categories still deliberately OFF — see tracking issue #256.

**SpotBugs gates `verify` too.** `spotbugs:check` (threshold Medium, effort Max) runs in verify phase, fails on any finding not excluded by `config/spotbugs-exclude.xml`. Fix finding in code first; exclude only deliberate pattern, with targeted `<Match>` (class + method) carrying XML comment giving reason — no uncommented `<Match>`. `-Dspotbugs.skip` skips locally. `mvn package` unaffected. In CI runs once, in `SpotBugs` job; test jobs skip it.

Re-measure backlog: maven-compiler-plugin 3.15 **ignores** `-Dmaven.compiler.compilerArgument=-Xlint:all`, so flag must go in root pom as `<compilerArgs><arg>-Xlint:all</arg></compilerArgs>`; run with `MAVEN_OPTS="-Duser.language=en -Duser.country=US"` or javac emits localised messages not bucketable by category.

CI (`build.yml`) runs two jobs every push: `Java 25` (minimum; tests) and `SpotBugs` (compiles, no tests). Both required checks on `master`. CI test builds pass `-Dspotbugs.skip=true -Dshade.skip=true`: no test reads shaded jar; `shade.skip` (root pom, default `false`) exists only because shade plugin has no user property for `skip`. Windows build (`Java 25 on Windows`) runs only on `master` and `3.*` pushes, nightly, manual dispatch. Skipped on feature and factory branches, so Windows-only bug shows after merge. Check branch on Windows first: `gh workflow run build.yml --ref <branch>`. Newer push to non-`master`/`3.*` branch cancels older run. Linux jobs build modules parallel (`-T 1C`); Windows stays serial (slower with `-T`), skips JaCoCo. All CI JVMs run C1-only (`JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1`); test jobs pass `-Dsurefire.forkCount=1` (pom property `surefire.forkCount`, default `1.5C` for local builds): with `-T 1C`, `1.5C` started 116 test JVMs on 4-core runner. Took Maven step from ~4 min to 1–2 min per job (2026-10-11 benchmark).
Bundled-JRE version single source of truth = `<jre.version>` in root `pom.xml` — keep in sync with CI `setup-java` version on JDK bumps. `<jre.build>` next to it = exact Temurin build hosted JREs linked from, so Mac aarch64, Mac x64, Windows bundle same build; on bump pick one Adoptium published for all three, and update `JMODS_BUILD` + `JMODS_SHA256` in `build-mac-jre.yml` (aarch64 is cross-linked from Temurin's separate jmods archive).
Push whose head commit message contains `[full-ci]` runs all three jobs (`Java 25`, `SpotBugs`, `Java 25 on Windows`) on feature branch — alternative to `gh workflow run build.yml --ref <branch>`.
`nightly-triage.yml` triages failed scheduled runs: re-runs failed jobs once — green = `flaky` (ledger issue, or issue after 2 flaky nights in 7); red with infra signature = ntfy only. Anything else `deterministic`: one issue per signature labelled `from:nightly` + `nightly:deterministic`, auto-approved only with resolvable `### Files` list, under caps (1 attempt/signature/day, max 3 open, escalation to `needs-triage` + ntfy after 2 failed attempts); issues close themselves when jobs pass again. Other labels: `nightly:flaky`, `nightly:infra`, `nightly:forward-compat`. Rolling issues `nightly: flaky ledger`, `nightly: infra streak`, `nightly: drift log` hold state in HTML comment — don't edit by hand. Kill switches: repo variables `NIGHTLY_TRIAGE=0` (whole loop), `NIGHTLY_AUTOAPPROVE=0` (no automatic `agent:approved`). Replay run: `gh workflow run nightly-triage.yml -f run_id=<id> -f dry_run=true`. Fixes to nightly issues must not delete/loosen assertions or add `@Disabled`/`assume` skips without stated reason in PR body.

Source **UTF-8** (compiler / surefire / javadoc / `propertiesEncoding`). One exception: **maven-resources-plugin `<encoding>` stays `ISO-8859-1`** — resource *filtering* also runs over binary resources (e.g. `RouteConverterPortable.exe`); multi-byte encoding throws `MalformedInputException` on binary bytes. Don't "helpfully" flip to UTF-8.

**i18n keys.** UI strings in `RouteConverter_<lang>.properties`; **no** no-suffix base bundle. `CombinedResourceBundle` loads English (`_en`) as fallback first, so key missing in active locale degrades to English instead of throwing `MissingResourceException`. Rule: **add every new UI key to both `_en` and `_de`** (German = maintainer's co-primary locale) — `ResourceBundleTest.everyEnglishKeyIsTranslatedInGerman` fails build on `_en` key with no `_de` translation. Other locales may lag, fall back to English. (History: `_en`-only keys once crashed German Save As dialog before fallback existed.)

## Module layout

Reactor modules in root `pom.xml`. Roughly:

- **Libraries** — `navigation-formats` (format engine), `gpx`, `kml`, `common`, `common-gui`, `download`, `routing-service`, `elevation-service`, `mapsforge-*`/`mapview` (map rendering), `geocoding-service`, …
- **App bases** — `route-converter-gui` (shared GUI base, Crowdin target holding `RouteConverter_*.properties`) and `route-converter` (app).
- **Platform builds** — `RouteConverter{Windows,Mac,Linux,Portable,CmdLine}` (produce installers/jars).

**Layering.** Non-GUI utilities in `common` (e.g. `Transfer` — byte-size/time formatters `formatSize`/`formatTime`); GUI helpers in `common-gui` (e.g. `UIHelper` — `chooseDirectory`, look-and-feel). Routing, format, service modules depend on `common`, **not** `common-gui` — don't pull GUI deps down into them (shared formatter needed by non-GUI module belongs in `common`, not `UIHelper`).

Catalog **server** (`https://api.routeconverter.com/`) = separate codebase; this repo defines wire schema + client tools. Server-side changes need coordination with that codebase.

## Code conventions

- **GPL header on every `.java`** under `slash.navigation.*` — copy verbatim from sibling; `@author Christian Pesch` line is convention.
- **Plural getters for repeated XML elements.** Repeated singular element `<include>` (JAXB field `include` → `List<String>`) gets getter `getIncludes()`. Cf. `Source.getIncludes()` vs `SourceType.getInclude()`.
- **IntelliJ GUI Designer: edit the `.form`, not `$$$setupUI$$$`.** `.form` = canonical layout; generated Java block overwritten on regen. Hide widget at runtime with `setVisible(false)`.
- **Tests use real JAXB binding objects, not mocked interfaces.** Construct `new ObjectFactory().create…()` + `new DataSourceImpl(...)` — see `WgetCommandBuilderTest`. Mocking interfaces explodes into stub sprawl.
- **Integration tests: classify hermetic vs external.** Hermetic ITs (temp files, sample data, no live services) run in normal coverage; live-service ITs (real HTTP, credentials, remote state) stay opt-in. Keep filenames aligned with Failsafe convention; change Maven includes deliberately, no second naming scheme.
- **Small, focused diffs**; match surrounding style.
- **Translations go through Crowdin** ([crowdin.com/project/routeconverter](https://crowdin.com/project/routeconverter)) — don't hand-edit `RouteConverter_*.properties`. Sync via Crowdin's native GitHub integration (PRs from `l10n_master`, opened as maintainer); old `.github/workflows/crowdin.yml` Action (`l10n` branch) disabled to avoid duplicate/competing PRs — don't re-enable both at once. Root `crowdin.yml` still governs file mapping/language codes (e.g. `nb→nb_NO`) for whichever path runs. Hand-added locale value fine when master needs it (e.g. new key German test requires): on push to `master`, `.github/workflows/crowdin-upload-translations.yml` uploads it to Crowdin (branch `master`, auto-approved), so next `l10n_master` PR keeps it instead of dropping (#445). Upload-only — opens no PR, no competition with native integration.
- **Rewording an English source string drops every locale's translation.** Crowdin treats changed text as new string: next sync deletes key from all `RouteConverter_*.properties`, machine translation refills without context. Missing German key fails `ResourceBundleTest.everyEnglishKeyIsTranslatedInGerman`, turns CI red on every push to `master`. Short dialog titles misread most: `feature-locked-title` "Sponsored function" came back as "sponsored event" in 15 locales, German included (#419). When rewording key: re-enter or approve German translation in Crowdin, give string context note, then **Sync Now**. Check German value in `l10n_master` PR before merge. Root `crowdin.yml` sets `commit_message` + `append_commit_message: false` so Crowdin's commits carry no `[ci skip]` and `build.yml` runs required `Java 25` and `SpotBugs` checks on `l10n_master` PR (rc/rc-meta#773). No empty commit needed; if PR still shows no checks, marker is back.
- **A translation fixed in the repo must also go into Crowdin, or the next sync reverts it.** GitHub integration only reads English source, writes translations back; never uploads edited `RouteConverter_*.properties`. `crowdin-upload-translations.yml` does that on every push to `master` (#445). Manual fallback with Crowdin CLI (v4) from up-to-date `master`: export `CROWDIN_PROJECT_ID` and `CROWDIN_PERSONAL_TOKEN` (`crowdin.yml` reads both from env), then run, one language per call (`-l` keeps only last flag): `crowdin upload translations -b master -l <code> --auto-approve-imported`. `-b master` required: integration keeps files in Crowdin branch `master`, without it CLI reports source file "does not exist" (`crowdin branch list`, `crowdin file list -b master` show where). Without `--auto-approve-imported` upload lands as mere suggestion, approved machine translation stays. Then **Sync Now**: `l10n_master` PR with no change to fixed keys proves Crowdin agrees (#421 → #422).
- **Release tags are plain `MAJOR.MINOR[.PATCH]`**, no `v` prefix.

## Contributing

Bugs and feature requests: [github.com/cpesch/RouteConverter/issues](https://github.com/cpesch/RouteConverter/issues) (desktop app also feeds error reports to maintainer). Send change:

1. Fork, branch, open PR against `master`.
2. **A human reviews and merges every PR** — no auto-merge. Automated review bots may comment; advisory only.
3. Keep CI matrix green; never commit secrets.

## Release notes

Every user-noticeable change (behaviour, UI, file formats, visible bug fixes) adds one bullet under `## Next release` in `RELEASE_NOTES.md`, in matching `### New features` / `### Changes` / `### Fixes` subsection. Write for users: symptom, not code; reference GitHub issue (`#NNN`) when exists; no class names. Purely internal changes add none; maintainer labels PR `no-user-impact`. `release-notes-check.yml` enforces on PRs changing module's `src/main` (translated `*_xx.properties` excepted; `_en` counts).

## CI & releases

GitHub Actions builds + tests on push/PR. Windows installers Authenticode-signed, standalone jars jar-signed via SignPath Foundation, in CI — contributors need no signing credentials.

**Publishing.** Tagged releases (`release.yml`) and rolling prerelease (`prerelease.yml`) each (a) `rsync` artefacts over SSH to download host and (b) create/refresh GitHub Release; javadoc rsynced by `javadoc.yml`. Deploy auth = `rc-release-deploy@$RC_RELEASE_DEPLOY_HOST` account via ed25519 key in secret `RC_RELEASE_DEPLOY_SSH_KEY` (host in `RC_RELEASE_DEPLOY_HOST`). Targets under `/var/www/routeconverter.com/static/`: prerelease → `downloads/prereleases/`, release → `downloads/release/` + `downloads/previous-releases/<version>/`, javadoc → `javadoc/`. Canonical download host **`releases.routeconverter.com`** (`/latest`, `/prerelease`, `/previous-releases/<v>/`) — Apache vhost serving that static tree; javadoc at `static.routeconverter.com/javadoc/`.

rsync `Permission denied (publickey)` = **infra-side** break of deploy key (rotated `RC_RELEASE_DEPLOY_SSH_KEY`, or server's `authorized_keys` for `rc-release-deploy`), not repo bug — fix key, re-run failed job; builds need not repeat.

**Build-time secret injection** (e.g. crash-telemetry HMAC key, spec 00011). Secret baked into Maven-filtered resource at build, mirroring `apikey.properties`: resource holds `key=${prop}`, module pom enables `<filtering>true`, CI passes `-Dprop=${{ secrets.X }}` on `mvn package` line in reusable build workflows (`_build-linux-mac.yml`, `_build-windows.yml`). Two traps:
- **Declare the secret in the reusable workflow's `on.workflow_call.secrets`** even though callers use `secrets: inherit` — else `secrets.X` reads undefined and `actionlint` fails PR. `inherit` passes values; not declares them.
- **A test that asserts the unresolved-`${prop}`/placeholder state must use a test-scoped copy of the resource** (`src/test/resources/...`) keeping literal token. Test resources unfiltered, `target/test-classes` precedes `target/classes`, so it shadows injected main resource — else test passes on bare `mvn test` but fails in CI, where `mvn package -Dprop=X` filters real value in. Reproduce locally: `mvn -pl <mod> -Dprop=X test`.

## Notes for AI agents

- **Never publish data that users sent in.** User-contributed sample/test files (private samples checkout used by `*FormatIT` tests) confidential: never copy into this repo, test resources, screenshots, docs, examples — not even renamed or trimmed. Invent test data (e.g. hand-written GPX converted with RouteConverter itself) or use RouteConverter catalog data; hash-check every new data file against samples checkout (`shasum -a 256`) before push.
- Continue autonomously when next step reversible and strongly implied by repo context; stop only for real product/compatibility/architecture decisions.
- Always offer recommendation when presenting options, say why.
- Treat maintainer corrections on naming/placement/scope/style as standing preferences for rest of task.
- Durable notes not in this repo: feature and bug work → GitHub issues; stable agent instructions → here; temporary exploration stays in conversation.
- **Parallel agents and Maven.** Several agents running reactor builds (`-am`, `install`) at once contend for shared `~/.m2`, stall minutes with no output. Install reactor once (`./mvnw -o install -Dskip.unit.tests=true
  -Dskip.integration.tests=true -Djacoco.skip -Dspotbugs.skip`), then each agent builds only its modules offline (`./mvnw -o -pl <mod1>,<mod2> verify`), without `-am` or `install`. Max three Maven-heavy agents concurrently; start anything maybe >~2 minutes in background with output to log. Snapshots go stale once `master` moves: rebuild (or use `-am`) before trusting single-module build after merge.