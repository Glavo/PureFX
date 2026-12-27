# Oruto development guidelines

## Java and build

- Use Java 25 and the Gradle 9 wrapper. Every published module must declare a JPMS descriptor in `module-info.java`.
- Use LF line endings for text files. Write code, comments, documentation, and commit messages in English.

## Architectural guardrails

- Keep core modules and SPI contracts independent of `java.desktop`.

## Git Commit

- Only create commits when explicitly asked. Follow the existing concise imperative subject style (e.g., `Add ...`, `Prevent ...`, `Fix ...`).
- When an agent creates a commit, append a blank line followed by an `Assisted-by:` Git trailer in lowercase kebab-case (format examples only—never copy literally: `Assisted-by: codex:gpt-6.3-astra`, `Assisted-by: antigravity:gemini-4-neon`):
  1. If `HANE_ASSISTED_BY` is set in the environment, use its value verbatim.
  2. Otherwise, check whether `AGENTS.local.md` exists at the repository root (read it directly by path, as search tools may skip gitignored files) and apply any rule matching the current agent.
  3. Otherwise, if both the agent name and exact model identifier are explicitly known from runtime context or the user, use `Assisted-by: <agent>:<model>`.
  4. If the exact model identifier is still unknown, **never guess or infer from training data**—omit the model and write `Assisted-by: <agent>` (or `Assisted-by: ai` if the agent name is also unknown).