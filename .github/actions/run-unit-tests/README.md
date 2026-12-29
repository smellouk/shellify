# run-unit-tests

Composite action that runs Gradle unit tests, publishes a JUnit summary via `mikepenz/action-junit-report`, and uploads HTML reports as a build artifact.

## Inputs

| Input | Required | Description |
|---|---|---|
| `gradle-task` | Yes | Gradle task or tasks to run, separated by spaces (e.g. `testDebugUnitTest :core:domain:test`) |

## Usage

```yaml
- uses: ./.github/actions/run-unit-tests
  with:
    gradle-task: testDebugUnitTest :core:domain:test
```

`core:domain` is a plain Kotlin module without build variants, so `testDebugUnitTest` and `testReleaseUnitTest` skip its tests. Name `:core:domain:test` as well.

The calling job requires `permissions: checks: write` for the JUnit report action to post PR annotations.
