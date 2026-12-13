# Reason PVM Licensing – local development starter

This is the first backend milestone for the Reason PVM licence-token system.

## Included

- .NET 8 minimal API
- SQLite for local development
- PostgreSQL provider support for later Railway deployment
- Cryptographically random licence keys
- HMAC-SHA256 key hashing (raw keys are not stored)
- Licence activation and validation
- Configurable expiry and device limits
- Admin-only licence creation, revocation and device reset

## Not production-ready yet

This is a development foundation, not a finished paywall. Before public launch we still need:
- signed, short-lived offline grants for the agreed 72-hour offline allowance
- device-ID generation and secure local storage in the C# launcher
- rate limiting, request validation and audit logging
- admin dashboard and safer admin authentication
- database migrations, backups and deployment hardening
- private plugin download authorisation
- integration tests and security review

The launcher should generate a random installation ID and store it locally. Do not use invasive hardware fingerprinting.

## Requirements

Install the .NET 8 SDK.

## Run locally (PowerShell)

```powershell
$env:LICENCE_HASH_PEPPER = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
$env:LICENSING_ADMIN_KEY = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
dotnet restore .\\ReasonPVM.Licensing.Api\\ReasonPVM.Licensing.Api.csproj
dotnet run --project .\\ReasonPVM.Licensing.Api\\ReasonPVM.Licensing.Api.csproj
```

Keep both environment variables private. Do not commit them or paste them into chat. For repeated local runs, store them in your user environment or a local secrets manager, not in appsettings.json.

The API starts on the URL printed by `dotnet run`; `/health` should return `{"status":"ok",...}`.

## Create a licence (admin)

Send a POST request to `/api/admin/licences` with header `X-Admin-Key` set to your local admin key and JSON body:

```json
{ "durationDays": 30, "deviceLimit": 2, "lifetime": false }
```

The raw licence key is returned once. Save it securely; the database stores only its keyed hash.

## Activate

POST `/api/licences/activate`:

```json
{ "licenceKey": "RPVM-...", "deviceId": "random-installation-guid" }
```

## Validate

POST `/api/licences/validate` with the same fields.

## PostgreSQL later

Set `ConnectionStrings__Licensing` to a PostgreSQL connection string at deployment. The API selects Npgsql when the connection string looks like a PostgreSQL connection string; otherwise it uses SQLite.
