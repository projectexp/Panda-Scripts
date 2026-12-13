using System.Security.Cryptography;
using System.Text;
using Microsoft.EntityFrameworkCore;
using ReasonPVM.Licensing.Api;

var builder = WebApplication.CreateBuilder(args);

var connectionString = builder.Configuration.GetConnectionString("Licensing")
    ?? "Data Source=reasonpvm-licensing.db";

builder.Services.AddDbContext<LicensingDb>(options =>
{
    if (connectionString.StartsWith("Host=", StringComparison.OrdinalIgnoreCase) ||
        connectionString.Contains("Username=", StringComparison.OrdinalIgnoreCase))
        options.UseNpgsql(connectionString);
    else
        options.UseSqlite(connectionString);
});

builder.Services.AddSingleton<LicenceKeyService>();
builder.Services.AddEndpointsApiExplorer();

var app = builder.Build();

using (var scope = app.Services.CreateScope())
{
    var db = scope.ServiceProvider.GetRequiredService<LicensingDb>();
    await db.Database.EnsureCreatedAsync();
}

app.MapGet("/health", () => Results.Ok(new { status = "ok", service = "Reason PVM Licensing API" }));

// Admin-only: the raw key is returned once. Only its HMAC hash is stored.
app.MapPost("/api/admin/licences", async (
    CreateLicenceRequest request,
    HttpRequest http,
    LicensingDb db,
    LicenceKeyService keys,
    IConfiguration config) =>
{
    if (!AdminAuthorised(http, config)) return Results.Unauthorized();
    if (request.DurationDays is < 1 or > 36500 || request.DeviceLimit is < 1 or > 20)
        return Results.BadRequest(new { error = "DurationDays must be 1–36500 and DeviceLimit 1–20." });

    var rawKey = keys.Generate();
    var entity = new Licence
    {
        KeyHash = keys.Hash(rawKey),
        CreatedUtc = DateTimeOffset.UtcNow,
        ExpiresUtc = request.Lifetime ? null : DateTimeOffset.UtcNow.AddDays(request.DurationDays),
        DeviceLimit = request.DeviceLimit,
        IsRevoked = false
    };
    db.Licences.Add(entity);
    await db.SaveChangesAsync();

    return Results.Created($"/api/admin/licences/{entity.Id}", new
    {
        entity.Id,
        LicenceKey = rawKey, // display once; do not log this response
        entity.ExpiresUtc,
        entity.DeviceLimit
    });
});

app.MapPost("/api/licences/activate", async (
    ActivateRequest request,
    LicensingDb db,
    LicenceKeyService keys) =>
{
    if (string.IsNullOrWhiteSpace(request.LicenceKey) ||
        string.IsNullOrWhiteSpace(request.DeviceId) ||
        request.DeviceId.Length > 128)
        return Results.BadRequest(new { error = "A licence key and device ID are required." });

    var hash = keys.Hash(request.LicenceKey.Trim());
    var licence = await db.Licences.Include(x => x.Devices)
        .SingleOrDefaultAsync(x => x.KeyHash == hash);

    if (licence is null || licence.IsRevoked)
        return Results.Unauthorized();

    var now = DateTimeOffset.UtcNow;
    if (licence.ExpiresUtc is not null && licence.ExpiresUtc <= now)
        return Results.Json(new { error = "licence_expired" }, statusCode: 403);

    var device = licence.Devices.SingleOrDefault(x => x.DeviceId == request.DeviceId);
    if (device is null)
    {
        var activeCount = licence.Devices.Count(x => x.IsActive);
        if (activeCount >= licence.DeviceLimit)
            return Results.Json(new { error = "device_limit_reached", deviceLimit = licence.DeviceLimit }, statusCode: 403);

        device = new DeviceActivation { DeviceId = request.DeviceId, FirstActivatedUtc = now, IsActive = true };
        licence.Devices.Add(device);
    }
    else
    {
        device.IsActive = true;
        device.LastSeenUtc = now;
    }

    await db.SaveChangesAsync();
    return Results.Ok(new
    {
        status = "active",
        licenceId = licence.Id,
        expiresUtc = licence.ExpiresUtc,
        deviceLimit = licence.DeviceLimit,
        activatedDevices = licence.Devices.Count(x => x.IsActive),
        // Offline signed grants are intentionally added in a later milestone.
        offlineGrant = (string?)null
    });
});

app.MapPost("/api/licences/validate", async (
    ValidateRequest request,
    LicensingDb db,
    LicenceKeyService keys) =>
{
    if (string.IsNullOrWhiteSpace(request.LicenceKey) || string.IsNullOrWhiteSpace(request.DeviceId))
        return Results.BadRequest(new { error = "A licence key and device ID are required." });

    var hash = keys.Hash(request.LicenceKey.Trim());
    var licence = await db.Licences.Include(x => x.Devices)
        .SingleOrDefaultAsync(x => x.KeyHash == hash);

    if (licence is null || licence.IsRevoked ||
        (licence.ExpiresUtc is not null && licence.ExpiresUtc <= DateTimeOffset.UtcNow))
        return Results.Json(new { status = "invalid" }, statusCode: 403);

    var device = licence.Devices.SingleOrDefault(x => x.DeviceId == request.DeviceId && x.IsActive);
    if (device is null) return Results.Json(new { status = "device_not_activated" }, statusCode: 403);

    device.LastSeenUtc = DateTimeOffset.UtcNow;
    await db.SaveChangesAsync();

    return Results.Ok(new { status = "valid", expiresUtc = licence.ExpiresUtc });
});

app.MapPost("/api/admin/licences/{id:long}/revoke", async (
    long id, HttpRequest http, LicensingDb db, IConfiguration config) =>
{
    if (!AdminAuthorised(http, config)) return Results.Unauthorized();
    var licence = await db.Licences.FindAsync(id);
    if (licence is null) return Results.NotFound();
    licence.IsRevoked = true;
    await db.SaveChangesAsync();
    return Results.Ok(new { status = "revoked", licence.Id });
});

app.MapPost("/api/admin/licences/{id:long}/devices/{deviceId}/reset", async (
    long id, string deviceId, HttpRequest http, LicensingDb db, IConfiguration config) =>
{
    if (!AdminAuthorised(http, config)) return Results.Unauthorized();
    var licence = await db.Licences.Include(x => x.Devices).SingleOrDefaultAsync(x => x.Id == id);
    if (licence is null) return Results.NotFound();
    var device = licence.Devices.SingleOrDefault(x => x.DeviceId == deviceId);
    if (device is null) return Results.NotFound();
    device.IsActive = false;
    await db.SaveChangesAsync();
    return Results.Ok(new { status = "device_deactivated" });
});

app.Run();

static bool AdminAuthorised(HttpRequest request, IConfiguration config)
{
    var expected = config["LICENSING_ADMIN_KEY"];
    var supplied = request.Headers["X-Admin-Key"].FirstOrDefault();
    if (string.IsNullOrEmpty(expected) || string.IsNullOrEmpty(supplied)) return false;
    return CryptographicOperations.FixedTimeEquals(
        Encoding.UTF8.GetBytes(expected), Encoding.UTF8.GetBytes(supplied));
}

public record CreateLicenceRequest(int DurationDays = 30, int DeviceLimit = 2, bool Lifetime = false);
public record ActivateRequest(string LicenceKey, string DeviceId);
public record ValidateRequest(string LicenceKey, string DeviceId);
