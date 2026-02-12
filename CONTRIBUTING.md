# Contributing

## 1. Workflow

1. Create a branch from latest main.
2. Make focused changes with tests/docs updates.
3. Run local checks.
4. Open PR with clear scope and risk notes.

## 2. Local Commands

```bash
./gradlew clean build
./gradlew test
./gradlew publishToMavenLocal
```

## 3. PR Checklist

- [ ] Build passes.
- [ ] Tests pass (or test impact explained).
- [ ] Docs updated for behavior/config changes.
- [ ] No sensitive data in code, logs, or docs.
- [ ] Backward compatibility impact documented.

## 4. Commit Message

Use concise messages, for example:

- `feat: add redis response payload capture`
- `fix: avoid freemarker bean conflict`
- `docs: simplify configuration guide`

## 5. Scope Guidelines

- Keep PR small and reviewable.
- Avoid unrelated refactors in the same PR.
- Prefer explicit migration notes when changing defaults.
