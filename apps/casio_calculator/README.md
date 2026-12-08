# Casio calculator

This directory contains the source of the calculator previously distributed in the `plugin-sources-v1` release archive. The generic plugin workflow prefers this tracked source for `casio_calculator`, so future changes cannot accidentally rebuild an older archive.

Host API 17 adds native Assistant tools for scientific expressions, all 17 advanced modes, numeric solving, result conversions and memory. Every advanced tool reuses the UI calculation implementation and publishes its existing input instructions and example. Natural requests do not need to name the calculator.

The CI coverage executable exercises every advanced-mode example, 22 basic and mixed scientific arithmetic cases, and 2662 generated mixed-operation expressions. Builds, tests and packaging run only in GitHub Actions.
