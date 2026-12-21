using System.Reflection;

namespace Denz.Api;

public sealed class BuildVersion
{
    public string Value { get; } = typeof(BuildVersion).Assembly
        .GetCustomAttribute<AssemblyInformationalVersionAttribute>()!.InformationalVersion;
}
