# Project Agent Instructions

- Before working in this repository, check repository-local agent instructions and project-local skills first. Prefer `AGENTS.md`, `CLAUDE.md`, `.github/copilot-instructions.md`, and `.agents/skills` in this project over user-home or global defaults.

## Issue tracking

- Always use the PippyPlayer project in Linear for issues. Do not use GitHub Issues.

## Required project skill naming

- Project-local skills inherit their scope from the repository. Whenever creating or updating one, omit the project name (including PippyPlayer in any capitalization) from its folder, handle, frontmatter name and description, Markdown title, and UI metadata. Apply this rule from the first scaffold, overriding generator defaults.
- Use the requested handle and title exactly. For action skills, use the pattern `$test-this` and **Test This**. Match the folder and frontmatter name to the handle without `$`. Match the H1 and `interface.display_name` to the title.
- Pass the title explicitly when generating `agents/openai.yaml`. Before finishing, verify the generated metadata and heading against the requested names and run skill validation.

## Local sessions

- Use [start-this](.agents/skills/start-this/SKILL.md) to run PippyPlayer on the Android TV emulator and open its live remote in the Codex in-app browser.
- Use [stop-this](.agents/skills/stop-this/SKILL.md) to close the remote and end the local test session.

## DLNA and Stash server references

- Before working with DLNA or Stash, read the [media server reference index](docs/media-server-reference.md) and the relevant server reference: [DLNA / UPnP](docs/dlna-server.md) or [Stash GraphQL](docs/stash-graphql-server.md).
- Use these references for schema metadata and generic read-only interrogation examples. Never save private server query results, library records, saved-filter definitions, installation addresses, or credentials in docs or fixtures; schemas are allowed. Write documentation for general audiences. For GraphQL, also consult the [sample scene query](docs/stash-scenes.graphql) and [selected schema snapshot](docs/stash-graphql-schema-2026-11-15.json). Treat historical observations as dated evidence, not guaranteed current server behavior.

## GitHub releases

- Load the [Release Regressions](.agents/skills/release-regressions/SKILL.md) when preparing or publishing a PippyPlayer release, or investigating a published regression. After publication, complete its regression checks in the same task. The project authorizes fixing, committing, and publishing a verified patch for a confirmed regression without a separate prompt.
- Use the GitHub CLI (`gh release`) directly for all GitHub release operations, including inspecting, creating, publishing, editing, and uploading release assets.
- Do not discover, inspect, or try GitHub connector/plugin/MCP tools for release tasks. Do not spend a tool call or commentary turn checking or explaining whether the connector supports releases; `gh` is the required path from the start.
- If `gh` fails or is unavailable, stop and report the failure. Do not switch to a connector, browser, or other release provider.
