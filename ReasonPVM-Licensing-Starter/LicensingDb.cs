using Microsoft.EntityFrameworkCore;

namespace ReasonPVM.Licensing.Api;

public sealed class LicensingDb(DbContextOptions<LicensingDb> options) : DbContext(options)
{
    public DbSet<Licence> Licences => Set<Licence>();
    public DbSet<DeviceActivation> DeviceActivations => Set<DeviceActivation>();

    protected override void OnModelCreating(ModelBuilder modelBuilder)
    {
        modelBuilder.Entity<Licence>()
            .HasIndex(x => x.KeyHash).IsUnique();

        modelBuilder.Entity<Licence>()
            .HasMany(x => x.Devices)
            .WithOne()
            .HasForeignKey(x => x.LicenceId)
            .OnDelete(DeleteBehavior.Cascade);

        modelBuilder.Entity<DeviceActivation>()
            .HasIndex(x => new { x.LicenceId, x.DeviceId }).IsUnique();
    }
}

public sealed class Licence
{
    public long Id { get; set; }
    public required string KeyHash { get; set; }
    public DateTimeOffset CreatedUtc { get; set; }
    public DateTimeOffset? ExpiresUtc { get; set; }
    public int DeviceLimit { get; set; } = 2;
    public bool IsRevoked { get; set; }
    public List<DeviceActivation> Devices { get; set; } = [];
}

public sealed class DeviceActivation
{
    public long Id { get; set; }
    public long LicenceId { get; set; }
    public required string DeviceId { get; set; }
    public DateTimeOffset FirstActivatedUtc { get; set; }
    public DateTimeOffset LastSeenUtc { get; set; } = DateTimeOffset.UtcNow;
    public bool IsActive { get; set; } = true;
}
