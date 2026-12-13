using System.Security.Cryptography;
using System.Text;

namespace ReasonPVM.Licensing.Api;

public sealed class LicenceKeyService(IConfiguration configuration)
{
    public string Generate()
    {
        var bytes = RandomNumberGenerator.GetBytes(20);
        var value = Convert.ToHexString(bytes);
        return $"RPVM-{value[..5]}-{value[5..10]}-{value[10..15]}-{value[15..20]}";
    }

    public string Hash(string licenceKey)
    {
        var pepper = configuration["LICENCE_HASH_PEPPER"];
        if (string.IsNullOrWhiteSpace(pepper))
            throw new InvalidOperationException("LICENCE_HASH_PEPPER must be configured.");
        using var hmac = new HMACSHA256(Encoding.UTF8.GetBytes(pepper));
        return Convert.ToHexString(hmac.ComputeHash(Encoding.UTF8.GetBytes(licenceKey.Trim().ToUpperInvariant())));
    }
}
