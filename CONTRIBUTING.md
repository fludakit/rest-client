# Contributing

Use Java 21 or newer and run `sh ./mvnw verify` (Windows: `.\mvnw.cmd verify`) from the project root. CI verifies Java 21 and 25.

Keep the core usable without CDI or JSON-B. Transport implementations exchange encoded HTTP messages; serialization belongs in message converters. Test behavior through the public client or connector interface. HTTP tests must use loopback servers rather than external endpoints.

Built clients may be shared; request specifications and builders are mutable and must remain local to a caller. Document thread-safety and ownership for new extensions.

Build the documentation with:

```shell
python -m pip install -r docs/requirements.txt
python -m mkdocs build --strict
```
