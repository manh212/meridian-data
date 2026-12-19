# Meridian Data working agreements

Read this file, [README](README.md), [test coverage](docs/testing.md) and the applicable module guide before editing. Use the shared [work templates](https://github.com/manh212/pkg-7f3c9a2e/blob/master/docs/work-templates.md) and [interface rules](https://github.com/manh212/pkg-7f3c9a2e/blob/master/docs/ux-guidelines.md).

- Investigate a new feature, clarify one open behavior at a time and wait for the owner's approval of the scope and acceptance criteria before implementing. Revisit material changes to the agreement.
- Keep identifiers, documentation and commits in English. Use Vietnamese for new or changed interface text. Write clear code without new code comments.
- Give each button a short functional name. Use visible text when available. Never append a role, a repeated explanation or instructions to the name. Supply a concise name for icon-only actions. Expose state through accessibility properties. Check reading order and return focus in source and tests. The owner verifies speech and navigation on a phone.
- Review the source and diff. Commit directly to master. Leave execution, packaging and publication to GitHub Actions. Use targeted tests for ordinary changes. Run the full matrix when requested or when shared infrastructure warrants it.
- Identify the source revision, package ID, required host API and consumers. Check the actual test report. Read failure logs before fixing and follow the new run. Distinguish missing evidence, skipped tests and failures.
- Report verified package and catalog versions for a publishing change. Launcher has a dedicated publisher. A test run alone must never publish a package. Stable releases and upstream synchronization require an explicit request.
