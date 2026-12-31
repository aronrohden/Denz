using System.Security.Cryptography;
using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;

namespace Denz.Api.Sync;

public enum FieldKind { Text, Code, Ref, Integer, Real, Boolean, Instant }

public sealed record FieldSpec(
    string Name, FieldKind Kind, bool Nullable, int? MaxLength = null, decimal? Min = null, decimal? Max = null,
    bool Multiline = false);

public sealed record SyncEntityType(string Code, bool Singleton, IReadOnlyList<FieldSpec> Fields);

// The allowlist of synced types, declared in backend/contracts/sync-types.json.
public sealed partial class SyncTypeRegistry
{
    public const int MaxFields = 100;
    public const int MaxTextLength = 2000;

    // Property names the table layout uses itself.
    private static readonly string[] ReservedFields = ["type", "id", "created_at", "deleted_at", "del", "seq", "timestamp"];

    private static readonly JsonSerializerOptions Options = new(JsonSerializerDefaults.Web)
    {
        Converters = { new JsonStringEnumConverter(JsonNamingPolicy.CamelCase, allowIntegerValues: false) },
        UnmappedMemberHandling = JsonUnmappedMemberHandling.Disallow,
        RespectRequiredConstructorParameters = true,
        AllowDuplicateProperties = false,
    };

    private readonly Dictionary<string, SyncEntityType> types;

    private SyncTypeRegistry(IReadOnlyList<SyncEntityType> list, string version)
    {
        types = list.ToDictionary(type => type.Code, StringComparer.Ordinal);
        Version = version;
    }

    public string Version { get; }

    public IReadOnlyCollection<SyncEntityType> Types => types.Values;

    public SyncEntityType? Find(string code) => types.GetValueOrDefault(code);

    public static SyncTypeRegistry Load()
    {
        using var stream = typeof(SyncTypeRegistry).Assembly.GetManifestResourceStream("sync-types.json")!;
        using var reader = new StreamReader(stream);
        return Parse(reader.ReadToEnd());
    }

    public static SyncTypeRegistry Parse(string json)
    {
        var declared = JsonSerializer.Deserialize<Declaration>(json, Options)!.Types;
        foreach (var type in declared)
        {
            var names = type.Fields.Select(field => field.Name).ToArray();
            if (!TypeCode().IsMatch(type.Code) || names.Length > MaxFields || names.Distinct().Count() != names.Length ||
                type.Fields.Any(field => !FieldName().IsMatch(field.Name) || ReservedFields.Contains(field.Name) ||
                    field.Name.EndsWith("_changed_at", StringComparison.Ordinal) ||
                    (field.Kind == FieldKind.Text && field.MaxLength is not (>= 1 and <= MaxTextLength)) ||
                    (field.Multiline && field.Kind != FieldKind.Text)))
            {
                throw new InvalidDataException($"Invalid sync type '{type.Code}'.");
            }
        }

        using var document = JsonDocument.Parse(json);
        using var canonical = new MemoryStream();
        using (var writer = new Utf8JsonWriter(canonical))
        {
            WriteCanonical(writer, document.RootElement);
        }
        return new SyncTypeRegistry(declared, Convert.ToHexStringLower(SHA256.HashData(canonical.ToArray())));
    }

    // Canonical form, which the app reproduces: no whitespace, object members in ordinal order, types ordered
    // by code, fields by name, absent members omitted and numbers as written in the file.
    private static void WriteCanonical(Utf8JsonWriter writer, JsonElement value)
    {
        switch (value.ValueKind)
        {
            case JsonValueKind.Object:
                writer.WriteStartObject();
                foreach (var property in value.EnumerateObject().OrderBy(property => property.Name, StringComparer.Ordinal))
                {
                    writer.WritePropertyName(property.Name);
                    WriteCanonical(writer, property.Value);
                }
                writer.WriteEndObject();
                break;
            case JsonValueKind.Array:
                writer.WriteStartArray();
                foreach (var item in value.EnumerateArray().OrderBy(SortKey, StringComparer.Ordinal))
                {
                    WriteCanonical(writer, item);
                }
                writer.WriteEndArray();
                break;
            default:
                value.WriteTo(writer);
                break;
        }
    }

    private static string SortKey(JsonElement item) =>
        (item.TryGetProperty("code", out var key) ? key : item.GetProperty("name")).GetString()!;

    [GeneratedRegex(@"\A[a-z_]{1,40}\z")]
    private static partial Regex TypeCode();

    [GeneratedRegex(@"\A[a-z][a-z0-9_]{0,62}\z")]
    private static partial Regex FieldName();

    private sealed record Declaration(IReadOnlyList<SyncEntityType> Types);
}
