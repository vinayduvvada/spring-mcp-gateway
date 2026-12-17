# Contributing

Thanks for helping improve spring-mcp-gateway.

## Build and test

Requirements: Java 17 or newer and Maven 3.8 or newer.

```bash
mvn -B clean verify
```

CI runs the same build on JDK 17 and JDK 21.

## Pull requests

- Keep changes focused. One fix or feature per pull request.
- Add or update tests for behavior changes. Security, routing, RBAC, protocol handling, and error shapes need tests.
- Update README.md, SCOPE.md, and CHANGELOG.md when user-facing behavior or configuration changes.
- Do not add version numbers to code comments. Keep inline comments to one line. Javadoc blocks may stay multi-line.
- Do not use em dashes in prose. Use commas, colons, or short sentences.
- Never commit credentials, tokens, private keys, or real upstream secrets. Use placeholders in examples.

## Developer Certificate of Origin

Contributions are accepted under the Developer Certificate of Origin. Sign off every commit:

```bash
git commit -s -m "Describe the change"
```

The sign-off adds a `Signed-off-by` line with your name and email. It certifies that you have the right to submit the work under the Apache License 2.0.

## Security issues

Do not open a public issue for a vulnerability. Use GitHub private vulnerability reporting for the repository when it is enabled. If that is unavailable, contact the maintainer through the GitHub profile linked in the POM and share only enough detail to establish a private channel.
