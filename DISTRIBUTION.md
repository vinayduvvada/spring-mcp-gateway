# Distribution checklist

Status: GitHub repository public and Maven Central 0.1.0 published on December 16, 2026. Remaining: tag v0.1.0 and GitHub release, repository topics and private vulnerability reporting, then the registry and listing steps below.

## 1. GitHub repository

1. Create the public repository `vinayduvvada/spring-mcp-gateway`.
2. Before the first commit, confirm `NEXT-STEPS.md` and any `spring-ai-agent-*.patch` or notes files are not staged. They are in `.gitignore` because they are personal working notes, not library documentation.
3. Push `main`, confirm the CI workflow passes on JDK 17 and JDK 21, and enable private vulnerability reporting.
4. Add repository topics such as `mcp`, `model-context-protocol`, `spring-boot`, `spring`, `gateway`, `oauth2`, and `java`.
5. Tag the release after Maven Central succeeds: `git tag v0.1.0 && git push --tags`. Create a GitHub release from CHANGELOG.md.

## 2. Maven Central

Published coordinates:

- Parent: `io.github.vinayduvvada:spring-mcp-gateway:0.1.0`
- Core: `io.github.vinayduvvada:spring-mcp-gateway-core:0.1.0`
- Starter: `io.github.vinayduvvada:spring-mcp-gateway-starter:0.1.0`

The demo module sets `skipPublishing` and deploy skip, so it stays out of the Central bundle. Coordinates are immutable after the first publish. The core artifact was renamed from the scaffold name `gateway-core` to `spring-mcp-gateway-core` before publication for that reason.

Before deploying:

1. Sign in to the Sonatype Central Portal. If you sign up with GitHub, the `io.github.vinayduvvada` namespace may already be verified. Check View Namespaces.
2. If the namespace is not verified, follow the Portal instructions. Sonatype may ask for a temporary public GitHub repository named exactly the assigned verification key. Delete that temporary repository after verification.
3. Generate a Central Portal user token. Put the token username and password in `~/.m2/settings.xml` under server id `central`. Do not put a Portal password or token in this repository.

```xml
<settings>
  <servers>
    <server>
      <id>central</id>
      <username>TOKEN_USERNAME</username>
      <password>TOKEN_PASSWORD</password>
    </server>
  </servers>
</settings>
```

4. Create a GPG key pair if you do not already have one for releases. Publish the public key to a Central-supported keyserver such as `keyserver.ubuntu.com`, `keys.openpgp.org`, or `pgp.mit.edu`. Sign with the primary key, not only a subkey.

```bash
gpg --full-generate-key
gpg --list-secret-keys --keyid-format long
gpg --keyserver keyserver.ubuntu.com --send-keys YOUR_KEY_ID
```

5. Verify locally. This must pass without a GPG key because signing is in the release profile only.

```bash
mvn -B clean verify
```

6. Deploy with signing. The Central plugin is configured with `autoPublish=false`, so the deployment stops at VALIDATED for manual review.

```bash
mvn -B -Prelease clean deploy
```

Or use the manual GitHub Actions workflow `.github/workflows/release.yml` (added Dec 15, 2026). It never runs on push or tag. It needs a `maven-central` environment and the secrets `CENTRAL_TOKEN_USERNAME`, `CENTRAL_TOKEN_PASSWORD`, `MAVEN_GPG_PRIVATE_KEY`, and `MAVEN_GPG_PASSPHRASE`. It uploads the same validated deployment, publishing still happens by hand in the Portal.

7. In the Central Portal, review the validated deployment. Publish it manually if the artifacts, POM metadata, sources, javadoc, and signatures look right. Drop it if anything is wrong, fix, and redeploy. A published version cannot be changed or deleted.
8. After publishing, verify the artifacts resolve from Maven Central, then record the first ADOPTION.md snapshot with source and date.

Sources: https://central.sonatype.org/publish/publish-portal-maven/ and https://central.sonatype.org/publish/requirements/

## 3. Automatic indexes

mvnrepository and libraries.io index Maven Central automatically. No submission is needed. After the first publish, check both pages, confirm the starter and core artifacts appear, and record the links in ADOPTION.md.

## 4. MCP Registry: do not list yet

Draft: `docs/distribution/server.json`.

Do not submit it in its current form. Two blockers:

- The Registry package types do not include Maven or Java packages, so the starter cannot be listed as a package.
- A remote listing needs a real publicly accessible MCP endpoint. The draft uses `https://gateway.example.com/mcp` as a placeholder. Never submit a placeholder, localhost, or example URL.

List later only if one of these becomes true:

- You operate a real public gateway endpoint and replace the placeholder URL with it.
- You publish a runnable OCI image and list it with `registryType: "oci"` plus the required image label. The Dockerfile now carries `LABEL io.modelcontextprotocol.server.name="io.github.vinayduvvada/spring-mcp-gateway"` (added Dec 15, 2026), so the remaining step is publishing the demo image, for example to GHCR, and using the OCI form of server.json. Note the demo image serves Streamable HTTP on port 8080, it is not a stdio server, so the registry entry must describe that honestly.

The Registry was in preview when this was prepared, with possible breaking changes or data resets. Re-check the current schema before any submission.

## 5. Awesome lists

### awesome-mcp-servers

Plausible fit after public launch, under Aggregators. Prerequisites:

1. Public GitHub repository.
2. Listed and claimed on Glama with quality and security scores. Glama likely needs the included Dockerfile and a runnable demo that answers `tools/list`.
3. Confirm the demo image builds and the gateway returns valid error tool entries when example upstreams are down.

Ready-to-paste entry draft. Replace the Glama badge path after claiming the Glama listing, and match the list format at submission time.

```markdown
- [vinayduvvada/spring-mcp-gateway](https://github.com/vinayduvvada/spring-mcp-gateway) [![vinayduvvada/spring-mcp-gateway MCP server](https://glama.ai/mcp/servers/vinayduvvada/spring-mcp-gateway/badges/score.svg)](https://glama.ai/mcp/servers/vinayduvvada/spring-mcp-gateway) ☕ 🏠 - Spring Boot MCP gateway starter with federation, OAuth 2.1 auth, per-tool RBAC, audit logging, and Server Card publishing.
```

### awesome-spring

Do not submit. ThomasVitale/awesome-spring has no libraries or starters section, so this project does not fit its current structure.

### awesome-spring-ai

Do not submit at launch. The gateway does not depend on Spring AI, so placement would be a stretch. Revisit only if a real Spring AI integration module is added.

## 6. Adoption tracking start

On publish day, add the first row to ADOPTION.md with:

- Maven Central artifact links and publish date.
- mvnrepository usages, if shown, with date.
- GitHub stars, forks, dependents, external issues, and external PRs, with date.
- Any named user only with a public reference or a letter.

Repeat monthly, snapshot quarterly, and archive screenshots of Central, mvnrepository, GitHub dependents, and any Registry page. Never cite a number without its source and date.
