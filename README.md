# Green Cloud Champions

[![Build](https://github.com/retit/green-cloud-champions/actions/workflows/build.yml/badge.svg)](https://github.com/retit/green-cloud-champions/actions/workflows/build.yml)

A gamified leaderboard for the carbon footprint of your teams' cloud accounts.
It fetches the monthly CO₂-equivalent emissions of each team's cloud projects,
ranks the teams, shows their history and awards achievements for reductions.

- **Leaderboard** per month, sortable by biggest reduction (default), most CO₂e
  saved or lowest emissions, with the change against the previous month in % and
  kg and a company-wide summary
- **History charts** of the last 13 months per team, plus a world map
- **Prerendered pages**, served from memory (see [Pages](#pages))
- **Achievements**, evaluated once every team has data for a month. Months of
  different length are compared by their daily averages. Admins can also grant
  custom achievements ("shoutouts") through the [API](#admin-api).

  | Achievement           | Awarded for                                                     | Requires                                               |
  |-----------------------|-----------------------------------------------------------------|--------------------------------------------------------|
  | 🏆 Reduction Champion | the largest reduction in % vs. the previous month (monthly)     | ≥ 1 % of the company's emissions in the previous month |
  | 💪 Most CO₂e Saved    | the most kg saved vs. the previous month (monthly)              | –                                                      |
  | 📉 Big Saver          | ≥ 20 % below the average of the previous 3 months               | data for each of the previous 3 months                 |
  | 🌱 Green Streak       | 3, 6 or 12 months in a row with ≥ 2 % reduction                 | –                                                      |
  | ⭐ Personal Best      | ≥ 5 % below the team's best month so far                        | data for at least 6 earlier months                     |
  | 📅 Annual Improver    | ≥ 10, 25 or 50 % below the previous calendar year (in December) | data for every month of both years                     |

AWS is supported through the AWS Sustainability API. Providers for GCP and
Azure are under development. The application is built with Quarkus 3 (Java 25), Qute
templates, an embedded, file-based H2 database with Flyway and a little Lit and
TypeScript, built with Vite and served through Quinoa. Users log in through
OpenID Connect, e.g. with Keycloak.

## Prerequisites

| Tool             | Needed for                                                                |
|------------------|---------------------------------------------------------------------------|
| JDK 25 or newer  | everything                                                                |
| Maven 3.9        | everything                                                                |
| Node.js and npm  | dev mode and `mvn package`, as Quinoa runs `npm install` and the Vite build (CI uses Node 26) |
| Docker or Podman | dev mode only, as Dev Services start Keycloak                             |

## Demo

To try the application without a cloud account, start it in dev mode and open
<http://localhost:8080/demo>:

```bash
git clone https://github.com/retit/green-cloud-champions.git
cd green-cloud-champions
mvn quarkus:dev
```

The pages `/demo` and `/demo/map` show four made-up teams with generated AWS,
Azure and GCP emissions for the 13 months up to the previous month. They work
in every mode, also in the packaged application, and don't touch the database.
The values are made up, and each team always gets the same curve. They are
chosen so that every team ranks differently in each sort order. The
achievements are evaluated from the values, by the same rules as the real ones.

## Dev mode

On the first start, dev mode (`mvn quarkus:dev`) starts a Keycloak container (Dev Services) with
the realm `green-cloud-champions` and the users `developer` / `developer` and
`admin` / `admin`. It also creates the H2 database in
`./data/green-cloud-champions.mv.db` and the three sample teams from
[`sample-teams.yaml`](src/main/resources/sample-teams.yaml). Their dashboard at
<http://localhost:8080> stays empty until a cloud provider is enabled (see
[Using real AWS data](#using-real-aws-data)).

Security checks are off in dev mode, so neither the UI nor the API needs a
login. To try the login, start dev mode with
`QUARKUS_SECURITY_AUTH_ENABLED_IN_DEV_MODE=true mvn quarkus:dev` and log in as
`developer` or `admin`. Changes of the code, the templates and the frontend
show up after reloading the page. The Quarkus Dev UI, which also links to
Keycloak, is at <http://localhost:8080/q/dev-ui>, the REST API docs are at
<http://localhost:8080/q/swagger-ui> (dev mode only) and the health checks are
at <http://localhost:8080/q/health>.

The database is kept across restarts. To start over, stop Quarkus and run
`rm -rf data`.

With rootless Podman on Linux, enable the user socket and point Testcontainers,
which Dev Services use, at it before starting Quarkus. Ryuk, which doesn't work
with rootless Podman, is already disabled in
[`testcontainers.properties`](src/main/resources/testcontainers.properties).

```bash
systemctl --user enable --now podman.socket
export DOCKER_HOST=unix:///run/user/$(id -u)/podman/podman.sock
```

## Teams file

The teams and their cloud projects are configured in a YAML file like
[`sample-teams.yaml`](src/main/resources/sample-teams.yaml):

```yaml
teams:
  definitions:
    - name: "Team Alpha"                 # required, identifies the team
      description: "Frontend development team"
      color: "#4CAF50"                   # required
      icon: "🌱"                         # default: 🌍
      projects:
        - provider: AWS                  # AWS, AZURE or GCP
          project-id: "123456789012"     # AWS account ID
          project-name: "Alpha AWS Account"  # default: the project ID
```

The file is applied at every startup, which creates new teams and projects and
updates existing ones. Teams are matched by name, so renaming one creates a new
team. Teams and projects removed from the file stay in the database.

## Using real AWS data

Once a cloud provider is enabled, the application fetches the last 12 months
from it at every startup and again at 02:00 on the 25th of every month. Startup
waits for this sync. AWS publishes a month's data around the 21st of the
following month.

1. **Credentials.** The application uses `AWS_ACCESS_KEY_ID` and
   `AWS_SECRET_ACCESS_KEY` if both are set, and otherwise the AWS SDK's
   [default credentials chain](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/credentials-chain.html)
   (profiles, SSO, IAM roles, …). The identity needs the IAM action
   `sustainability:GetEstimatedCarbonEmissions`. A member account of an AWS
   Organization only sees its own data, so use the management account to query
   several accounts.

2. **Teams.** Map the accounts to teams in your own [teams file](#teams-file)
   and point dev mode at it, which replaces the sample teams:

   ```bash
   export QUARKUS_CONFIG_LOCATIONS=$PWD/my-teams.yaml
   ```

3. **Start** with a fresh database, as the sample teams would otherwise stay
   in it next to yours:

   ```bash
   rm -rf data
   AWS_ENABLED=true mvn quarkus:dev
   ```

Instead of exporting the variables, you can put them into a `.env` file in the
project root, which git ignores. This works for all settings except
`DOCKER_HOST`, which must be a real environment variable.

## Using real GCP data

> [!NOTE]
> The GCP provider is under development.

## Using real Azure data

> [!NOTE]
> The Azure provider is under development.

## Running the packaged application

`mvn package` builds the frontend and the application into
`target/quarkus-app/`. Run it with
`java -jar target/quarkus-app/quarkus-run.jar`, which needs the whole
`quarkus-app` directory. For a single jar, add
`-Dquarkus.package.jar.type=uber-jar` and run
`target/green-cloud-champions-1.0.0-SNAPSHOT-runner.jar`. CI builds this jar
for every push to `main` and every pull request and keeps it for 30 days. The
application refuses to start if it was built with Quinoa disabled, i.e. without
the pages' scripts and styles.

Outside dev mode, the teams file, the database and the identity provider have
to be configured:

```bash
export TEAMS_FILE=/etc/green-cloud-champions/teams.yaml   # see "Teams file"
export DB_FILE=/var/lib/green-cloud-champions/database   # H2 file, without .mv.db
export OIDC_ISSUER_URL=https://keycloak.example.com/realms/green-cloud-champions
export OIDC_CLIENT_SECRET=<client secret>
export AWS_ENABLED=true
java -jar target/quarkus-app/quarkus-run.jar
```

`DB_FILE` must be absolute or start with `./` or `~/`. H2 creates the file and
its directories on the first start, and only one process can open it at a time.

### Identity provider (OIDC)

The dashboard redirects to an OpenID Connect provider for the login and keeps
the session in an encrypted cookie. The login returns to the page it was
started from. `OIDC_ISSUER_URL` is the provider's issuer, to which
`/.well-known/openid-configuration` is appended. The provider needs a client
(`OIDC_CLIENT_ID`, `green-cloud-champions` by default) with a secret
(`OIDC_CLIENT_SECRET`) for the authorization code flow. Its redirect URI is the
application's URL, e.g. `https://champions.example.com/*`, and its post-logout
redirect URI is `https://champions.example.com/`. If the provider doesn't allow
wildcards in redirect URIs, register `/`, `/map`, `/demo` and `/demo/map`. The
tokens have to contain the roles `user`, for the dashboard, and `admin`, for
the admin API. Users without the role `user` can log in, but are told that they
have no access.

Behind a reverse proxy that terminates TLS, also set
`QUARKUS_HTTP_PROXY_PROXY_ADDRESS_FORWARDING=true` and
`QUARKUS_HTTP_PROXY_ENABLE_FORWARDED_HOST=true`, so that the application sends
its public `https://` URL as redirect URI. Only set them behind a proxy that
overwrites the `X-Forwarded-*` headers.

#### Keycloak

Create a realm, e.g. `green-cloud-champions`, whose URL
`https://keycloak.example.com/realms/green-cloud-champions` is `OIDC_ISSUER_URL`. Add
the realm roles `user` and `admin` and the client, with *Client
authentication* and the *Standard flow* enabled and the URLs above as *Valid
redirect URI* and *Valid post logout redirect URI*. Use the realm for nothing
else, as the admin API accepts every access token of the realm with the role
`admin` (see [Audience](#audience)).

#### Other providers

The application is developed against Keycloak. The settings for other
providers follow their documentation and are untested. The application reads
the roles from the claims `groups` (e.g. Okta, authentik), `realm_access.roles`
(Keycloak) and `roles` (app roles of Microsoft Entra ID) of the access token.
Depending on the provider, also set:

| Setting                              | When                                                                                                                                          |
|--------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| `QUARKUS_OIDC_ROLES_SOURCE=idtoken`  | The login's access token isn't meant for this application, so it can't be verified, e.g. with Entra ID (for Graph), Okta's org authorization server and Auth0 (opaque). The roles must then be in the ID token. |
| `QUARKUS_OIDC_ROLES_ROLE_CLAIM_PATH` | The roles are in another claim, e.g. one that an Auth0 Action adds. This replaces the three claims above.                                     |
| [roles mapping](#roles-mapping)      | The roles have other names, e.g. company-wide groups or the group IDs of Entra ID.                                                            |
| `QUARKUS_OIDC_AUTHENTICATION_SCOPES` | Further scopes are needed, comma-separated, e.g. `groups` with Okta or `offline_access` for refresh tokens. Don't request `offline_access` from Keycloak, which issues refresh tokens anyway and whose offline tokens outlive its session. |
| `OIDC_AUDIENCE`                      | Other applications' tokens come from the same issuer, e.g. in an Entra ID tenant. See [Audience](#audience).                                 |
| `QUARKUS_OIDC_END_SESSION_PATH`      | The provider's discovery document has no `end_session_endpoint`, which the logout needs.                                                      |

Without a refresh token, the login session ends with the ID token. The next
page then leads through the provider's login, which doesn't ask for the
password while the provider's own session is active.

ZITADEL and Google are not supported: ZITADEL's roles claim is an object
instead of a list, which Quarkus can't read, and Google has no roles to tell
users from admins.

#### Audience

`OIDC_AUDIENCE` lists audiences (`aud` claim), comma-separated, and every token
the application receives must have one of them. Without it, the admin API
accepts any access token of the issuer with the role `admin`, e.g. another
application's token with an app role `admin`. With Entra ID, whose issuer is
the whole tenant, set it to the application's client ID, the audience of its ID
tokens and of access tokens for its own API. Once set, it applies to the ID
tokens, which are otherwise checked against the client ID, to the access tokens
of scripts and, as long as the roles are read from it, to the login's access
token.

#### Roles mapping

If the provider's roles or groups have other names, map them to `user` and
`admin` in `config/application.yaml` in the directory the application is
started in:

```yaml
quarkus:
  http:
    auth:
      roles-mapping:
        # name or ID of the provider's role or group: roles of the application
        "GCC-Users": user
        "GCC-Admins": admin,user
        "3fa85f64-5717-4562-b3fc-2c963f66afa6": user   # Entra ID group ID
```

## Configuration

All settings are in [`application.yaml`](src/main/resources/application.yaml)
and can be overridden with these environment variables:

| Variable                                     | Default                                    | Description                                                              |
|----------------------------------------------|--------------------------------------------|--------------------------------------------------------------------------|
| `TEAMS_FILE`                                 | –                                          | Path of the [teams file](#teams-file), required outside dev mode         |
| `DB_FILE`                                    | `./data/green-cloud-champions` in dev mode | Path of the H2 database file without `.mv.db`, required outside dev mode |
| `OIDC_ISSUER_URL`                            | –                                          | Issuer URL of the identity provider, required outside dev mode           |
| `OIDC_CLIENT_SECRET`                         | –                                          | Client secret, required outside dev mode                                 |
| `OIDC_CLIENT_ID`                             | `green-cloud-champions`                    | Client ID                                                                |
| `OIDC_AUDIENCE`                              | –                                          | Required audience of tokens, see [Audience](#audience)                   |
| `AWS_ENABLED`                                | `false`                                    | Fetch carbon data from AWS                                               |
| `AWS_REGION`                                 | `us-east-1`                                | Region of the AWS Sustainability API endpoint                            |
| `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` | –                                          | Static AWS credentials, otherwise the default credentials chain          |
| `CARBON_SYNC_CRON`                           | `0 0 2 25 * ?`                             | When the scheduled sync runs (Quartz cron, server time zone)             |
| `CARBON_SYNC_MONTHS`                         | `12`                                       | Months fetched per sync, ending with the previous month                  |
| `CARBON_HISTORY_MONTHS`                      | `13`                                       | Months shown in the history charts                                       |

The GCP and Azure providers are under development.

## Admin API

Outside dev mode, the admin endpoints require the role `admin`. They only
accept an access token of the identity provider, of a user or a service
account, e.g. with `-H "Authorization: Bearer $TOKEN"`. They don't accept the
dashboard's session cookie, so that no other website can make a logged-in
admin's browser call them (CSRF). The endpoints are documented in the Swagger
UI of dev mode.

```bash
# Fetch the last CARBON_SYNC_MONTHS months again now
curl -X POST http://localhost:8080/api/admin/sync

# Fetch a single month
curl -X POST http://localhost:8080/api/admin/sync/2026-10

# Grant a custom achievement to the team with ID 1
curl -X POST http://localhost:8080/api/admin/teams/1/achievements \
  -H 'Content-Type: application/json' \
  -d '{"title": "Cleanup Hero", "description": "Deleted 40 idle VMs", "badgeIcon": "🧹"}'

# Render the pages again right away after rendering has failed
curl -X POST http://localhost:8080/api/admin/pages/rebuild
```

Both sync endpoints answer `409 Conflict` without syncing while another sync is
running. The team IDs are listed by `GET /api/leaderboard/teams`.

## Pages

The pages are rendered on the server with Qute and kept in memory, so a request
only gets the finished HTML. A few Lit components add the history chart and the
tooltips of the trend lines and the map, sort the leaderboard, and show the team
selected in the list on the map. Everything else works without JavaScript, but
the leaderboard then always has its default order and the map always shows all
teams. The pages contain no user data and are the same for everyone with the
role `user`:

- `/` and `/map` show the latest month that all teams have data for.
- `/?period=2026-03` and `/map?period=2026-03` show another month with data.
- `/demo` and `/demo/map` show the [demo](#demo).

The pages are rendered again after every sync, even one that fails halfway,
and after granting a custom achievement. Changes show on the next page that is
opened, but not in tabs that are already open. If rendering fails, the
previous pages are kept and the error is logged. The first request at least 30
seconds later then tries again, or `POST /api/admin/pages/rebuild` right away.
Numbers and months are always in English.

## Tests

`mvn test` uses an in-memory H2 database and the sample teams. Keycloak, the
cloud providers and the scheduler are disabled, so the tests need no network,
container runtime or Node.js.

## Troubleshooting

- **Dev Services don't start Keycloak:** Check that Docker or Podman is running
  and, for Podman, that `DOCKER_HOST` is exported. Dev Services are also
  skipped if `quarkus.oidc.auth-server-url` is set, e.g. through
  `QUARKUS_OIDC_AUTH_SERVER_URL`.
- **"Database may be already in use":** Another process, e.g. a second dev
  mode or the packaged application, has the H2 file open. Stop it or give one
  of them a different `DB_FILE`.
- **Empty dashboard in dev mode:** No cloud provider is enabled, so nothing is
  synced. The [demo](#demo) works without one.
- **Slow startup with a provider enabled:** Startup waits for the initial sync
  of `CARBON_SYNC_MONTHS` months.
- **A month is missing for a team:** A month is only stored once every
  provider of the team has published it. Achievements are only evaluated once
  every team has it. Before the 25th, the previous month is often not
  available yet.
- **Emissions count as "Region unknown" next to the map:** Either the provider
  delivered no region for them, or the region is missing from the catalog in
  [`regions.json`](src/main/resources/map/regions.json). The sync logs a warning
  with the missing codes. Once they are added and the application is rebuilt,
  the stored emissions show up on the map without a new sync.

## Project layout

```
src/main/java/io/retit/greencloudchampions/
  ApplicationStartup    team setup, then the startup sync
  team/                 teams and their cloud projects, set up from the teams file
  emissions/            monthly emissions, reporting periods and reductions
  region/               the providers' regions and their locations on the world map
  sync/                 monthly sync of the emissions into the database
    provider/           cloud provider clients of AWS (SDK), Azure and GCP
  achievement/          achievements and the rules they are awarded by
  leaderboard/          ranking, company summary and history
  event/                CDI events between the packages
  demo/                 made-up data of the demo pages
  api/                  REST API (/api/leaderboard, /api/admin) and its JSON
  web/                  the pages (/, /map, /demo): endpoints and cache
    render/             Qute templates, page layout, scripts and styles
    model/              what the templates show: summary, team cards, world map, badges
    format/             numbers, periods, trends, colors and JSON as text
src/main/resources/
  application.yaml      configuration of all profiles
  sample-teams.yaml     teams of dev mode and tests
  db/migration/         Flyway schema
  map/                  outline of the world map and the catalog of the providers' regions
  templates/            Qute templates of the pages
src/main/webui/         styles and Lit + TypeScript components of the pages (Vite)
```

## License

[Apache License 2.0](LICENSE)
