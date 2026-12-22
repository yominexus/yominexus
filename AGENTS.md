# Working in this repository

## Changes to upstream files

`engines/suwayomi`, `webui` and `deployment/docker` follow the Suwayomi repositories. Put new code in new files where possible. Bound every change inside an upstream file with markers in the comment syntax of that file:

```kotlin
// YN -->
private val restoreOwner = ConcurrentHashMap<String, Int>()
// YN <--
```

- Use `{/* YN --> */}` between JSX children and `# YN -->` in shell, YAML, TOML, Dockerfiles and GraphQL.
- Mark deleted upstream code with `// YN: upstream code removed`.
- Keep a marked region to whole statements.
- Do not mark files that only exist here, import lines, docs, lockfiles, translations or generated code.

## Upstream updates

The upstream histories are part of this repository, so an update is a subtree merge:

```sh
git fetch --no-tags https://github.com/Suwayomi/Suwayomi-Server.git master
git merge -Xsubtree=engines/suwayomi FETCH_HEAD
```

Use `webui` for Suwayomi-WebUI (`master`) and `deployment/docker` for Suwayomi-Server-docker (`main`). Never squash these merges and never reuse an applied database migration ID.

## Branches

Work on `dev`. Pushing a `feat` or `fix` commit to `dev` publishes a prerelease, and to `main` a stable release.
