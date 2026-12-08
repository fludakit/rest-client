# Contributing

Thanks for your interest in contributing to **FluDa REST Client**!

This document describes how to set up the project, make changes, and submit them for review.

## Ways to contribute

- **Report bugs** or **request features** by opening a [GitHub issue](https://github.com/fludakit/rest-client/issues).
- **Fix bugs or add features** by opening a pull request (see below).

## Prerequisites

- JDK 21 or later. CI builds and tests on Java 21 and 25.
- Maven 3.9+ (or use the included wrapper `./mvnw`).
- Python and pip if you want to build the documentation.

## Building

Clone the repository and build everything:

```bash
git clone https://github.com/fludakit/rest-client.git
cd rest-client
./mvnw clean install
```

On Windows, use `.\mvnw.cmd clean install`.

## Project structure

```text
.
├── core/                   # fluda-rest-core — fluent API, connectors, and message converters
├── cdi/                    # fluda-rest-cdi — CDI production and disposal of RestClient
└── docs/                   # MkDocs reference documentation
```

The first stage contains no `config` module or MicroProfile Config integration.

## Code style

Formatting is driven by the committed [`.editorconfig`](.editorconfig) (including IntelliJ IDEA settings):

- Use 4-space indentation, a 120-column maximum line width, and CRLF line endings.
- Use explicit imports, with one class per import.
- Import layout: project classes, then `java.**` / `javax.**` / `jakarta.**`, then static imports.
- Keep formatting changes separate from functional changes.

Use IntelliJ IDEA's **Reformat Code** action (which reads `.editorconfig`), or your editor's equivalent, before
committing.

Keep the core usable without CDI or JSON-B. Transport implementations exchange encoded HTTP messages;
serialization belongs in message converters.

Built clients may be shared; request specifications and builders are mutable and must remain local to a caller.
Document thread safety and ownership for new extensions, including who closes connectors and converters.

## Testing

Run the unit tests:

```bash
./mvnw test
```

Run the full verification, including packaging and ModiTect module descriptor generation:

```bash
./mvnw clean verify
```

On Windows, use `.\mvnw.cmd` in place of `./mvnw`.

Test behavior through the public client or connector interface. HTTP tests run against embedded Tomcat started by the
`TomcatTestServer` fixture, which binds to the loopback interface; never call external endpoints. Tests use Weld for
CDI and require no external services or containers. Preserve coverage for
using the core without JSON-B and for declared response types, conversion, and resource disposal when changing
those behaviors.

## Documentation

Update the [reference documentation](docs/index.md) alongside API or behavior changes. Build it with:

```shell
python -m pip install -r docs/requirements.txt
python -m mkdocs build --strict
```

## Commits and pull requests

- Follow [Conventional Commits](https://www.conventionalcommits.org/): `feat:`, `fix:`, `docs:`,
  `chore:`, `ci:`, `build:`, `refactor:` (see the existing git history for examples).
- Keep each pull request to a single logical change, and reference any related issue.
- Add or update tests and documentation alongside the change.
- Describe the resulting behavior and the validation performed in the pull request.

## Related repositories

- [fludakit/bom](https://github.com/fludakit/bom) — Bill of Materials for FluDa modules.
- [fludakit/examples](https://github.com/fludakit/examples) — Runnable example applications.
- [fludakit/fludakit.github.io](https://github.com/fludakit/fludakit.github.io) — Reference documentation site.

## License

All contributions are licensed under the [Apache License, Version 2.0](LICENSE). By contributing you
agree that your contributions are licensed under the same terms.
