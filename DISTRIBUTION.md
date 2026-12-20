# Distribution checklist

Status: GitHub repository public, Maven Central 0.1.0 published on December 16, 2026, tag v0.1.0 and GitHub release published, repository topics set and private vulnerability reporting enabled. The multi-arch demo image `ghcr.io/vinayduvvada/spring-mcp-gateway:0.1.0` is public on GHCR and the Official MCP Registry listing `io.github.vinayduvvada/spring-mcp-gateway` 0.1.0 was published and verified active and latest on December 17, 2026. Glama listing claimed with release 0.1.0 published on December 17, 2026. TensorBlock awesome-mcp-servers entry merged December 18, 2026. mcpservers.org listing approved and live, checked December 19, 2026. Remaining: PulseMCP registry import check.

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

## 4. MCP Registry: listed

Listed in the Official MCP Registry as `io.github.vinayduvvada/spring-mcp-gateway` version 0.1.0, published December 17, 2026 and verified active and latest the same day. The listing uses the OCI route, since the Registry package types do not include Maven or Java packages:

- Package: `ghcr.io/vinayduvvada/spring-mcp-gateway:0.1.0`, public on GHCR, built for linux/amd64 and linux/arm64. The Registry validator requires a linux/amd64 variant, so an arm64-only image built on Apple Silicon is rejected. Build multi-arch with `docker buildx build --platform linux/amd64,linux/arm64 --provenance=false --push`.
- The Dockerfile carries `LABEL io.modelcontextprotocol.server.name="io.github.vinayduvvada/spring-mcp-gateway"`, matching the server name, as the Registry requires for OCI packages.
- Transport is streamable-http at `http://localhost:8080/mcp`, describing the demo image honestly. It is not a stdio server and there is no hosted public endpoint.
- The published `server.json` lives in the repository root. For a future version, update it, rebuild and push the image, then run `mcp-publisher login github` and `mcp-publisher publish` back to back, since the registry token is short-lived.

Never submit the old `docs/distribution/server.json` placeholder draft. It uses `https://gateway.example.com/mcp` as a placeholder URL, and a placeholder, localhost, or example URL must never be submitted as a remote listing.

The Registry was in preview when this was prepared, with possible breaking changes or data resets. Re-check the current schema before any future submission.

## 5. Directory listings

### Glama: claimed

Listed and claimed at https://glama.ai/mcp/servers/vinayduvvada/spring-mcp-gateway on December 17, 2026. Categories: Agent Security and Developer Tools. The build test bridges stdio to the demo over Streamable HTTP: Glama's proxy listens on port 8080, so the demo runs on port 18080 inside the Glama build and the bridge connects to `http://localhost:18080/mcp`. Release 0.1.0 is published as Latest with Auto-Release on; discovery score was 67% at publish time. The score badge is in README.md. Maintainer file `glama.json` is in the repository root.

### TensorBlock: merged

Entry merged into `docs/frameworks.md` in TensorBlock/awesome-mcp-servers on December 18, 2026 (PR #10579). Profile: https://tensorblock.co/mcp/servers/github-vinayduvvada-spring-mcp-gateway-e822c7f5. The TensorBlock badge is in README.md.

### mcpservers.org: live

Free form submitted December 17, 2026, Development category, remote connection unticked since there is no hosted public endpoint. Approved and live at https://mcpservers.org/servers/vinayduvvada/spring-mcp-gateway, checked December 19, 2026. The mcpservers.org badge is in README.md.

### PulseMCP: registry-fed

PulseMCP submissions were paused when checked December 17, 2026, and it imports from the Official MCP Registry, where this server is already listed. No submission action; check for the import and claim if it appears.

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
