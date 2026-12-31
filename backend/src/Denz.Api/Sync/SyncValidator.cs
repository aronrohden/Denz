using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Text.Unicode;
using Microsoft.AspNetCore.Http;

namespace Denz.Api.Sync;

// Row is set when the row is valid, Code when it is rejected.
public sealed record CheckedRow(string Type, string Id, SyncRow? Row, string? Code);

// Refusal is the status that refuses the whole request.
public sealed record CheckedPush(int? Refusal, IReadOnlyList<CheckedRow> Rows);

public static partial class SyncValidator
{
    public const int MaxRows = 30;
    public const int MaxRowBytes = 32 * 1024;
    public const int MaxRequestBytes = 1024 * 1024;
    public const string SingletonId = "self";

    public const string UnknownType = "unknown_type";
    public const string UnknownField = "unknown_field";
    public const string InvalidId = "invalid_id";
    public const string InvalidValue = "invalid_value";
    public const string TooLarge = "too_large";

    private static readonly JsonDocumentOptions Strict = new() { AllowDuplicateProperties = false, MaxDepth = 8 };

    public static CheckedPush Check(SyncTypeRegistry registry, ReadOnlyMemory<byte> body)
    {
        if (body.Length > MaxRequestBytes)
        {
            return Refuse(StatusCodes.Status413PayloadTooLarge);
        }
        if (!Utf8.IsValid(body.Span))
        {
            return Refuse(StatusCodes.Status400BadRequest);
        }

        try
        {
            using var document = JsonDocument.Parse(body, Strict);
            var root = document.RootElement;
            if (!HasExactly(root, "rows") || root.GetProperty("rows").ValueKind != JsonValueKind.Array)
            {
                return Refuse(StatusCodes.Status400BadRequest);
            }

            var rows = root.GetProperty("rows");
            if (rows.GetArrayLength() > MaxRows)
            {
                return Refuse(StatusCodes.Status413PayloadTooLarge);
            }
            return rows.EnumerateArray().All(IsRow)
                ? new CheckedPush(null, [.. rows.EnumerateArray().Select(row => CheckRow(registry, row))])
                : Refuse(StatusCodes.Status400BadRequest);
        }
        // InvalidOperationException: an escaped unpaired surrogate only fails when the string is read.
        catch (Exception exception) when (exception is JsonException or InvalidOperationException)
        {
            return Refuse(StatusCodes.Status400BadRequest);
        }
    }

    private static CheckedPush Refuse(int status) => new(status, []);

    // The shape the API contract requires. What the values may be depends on the type.
    private static bool IsRow(JsonElement row) =>
        HasExactly(row, "type", "id", "createdAt", "deletedAt", "fields") &&
        row.GetProperty("type").ValueKind == JsonValueKind.String &&
        row.GetProperty("id").ValueKind == JsonValueKind.String &&
        IsInteger(row.GetProperty("createdAt")) &&
        (row.GetProperty("deletedAt").ValueKind == JsonValueKind.Null || IsInteger(row.GetProperty("deletedAt"))) &&
        row.GetProperty("fields").ValueKind == JsonValueKind.Object &&
        row.GetProperty("fields").EnumerateObject().All(field =>
            HasExactly(field.Value, "v", "t") &&
            field.Value.GetProperty("v").ValueKind is not (JsonValueKind.Object or JsonValueKind.Array) &&
            IsInteger(field.Value.GetProperty("t")));

    private static bool HasExactly(JsonElement value, params ReadOnlySpan<string> names)
    {
        if (value.ValueKind != JsonValueKind.Object || value.GetPropertyCount() != names.Length)
        {
            return false;
        }
        foreach (var name in names)
        {
            if (!value.TryGetProperty(name, out _))
            {
                return false;
            }
        }
        return true;
    }

    private static bool IsInteger(JsonElement value) =>
        value.ValueKind == JsonValueKind.Number && value.TryGetInt64(out _);

    private static CheckedRow CheckRow(SyncTypeRegistry registry, JsonElement row)
    {
        var type = row.GetProperty("type").GetString()!;
        var id = row.GetProperty("id").GetString()!;
        CheckedRow Reject(string code) => new(type, id, null, code);

        if (JsonMarshal.GetRawUtf8Value(row).Length > MaxRowBytes)
        {
            return Reject(TooLarge);
        }
        if (registry.Find(type) is not { } declared)
        {
            return Reject(UnknownType);
        }
        if (declared.Singleton ? id != SingletonId : !Uuid().IsMatch(id))
        {
            return Reject(InvalidId);
        }

        var createdAt = row.GetProperty("createdAt").GetInt64();
        long? deletedAt = row.GetProperty("deletedAt") is { ValueKind: JsonValueKind.Number } deleted
            ? deleted.GetInt64()
            : null;
        if (createdAt < 0 || deletedAt < 0)
        {
            return Reject(InvalidValue);
        }

        var fields = new Dictionary<string, SyncField>(StringComparer.Ordinal);
        foreach (var property in row.GetProperty("fields").EnumerateObject())
        {
            if (declared.Fields.FirstOrDefault(field => field.Name == property.Name) is not { } spec)
            {
                return Reject(UnknownField);
            }
            var time = property.Value.GetProperty("t").GetInt64();
            if (time < 0 || !TryRead(spec, property.Value.GetProperty("v"), out var value))
            {
                return Reject(InvalidValue);
            }
            fields.Add(spec.Name, new SyncField(value, time));
        }
        return new CheckedRow(type, id, new SyncRow(type, id, createdAt, deletedAt, fields), null);
    }

    private static bool TryRead(FieldSpec spec, JsonElement json, out object? value)
    {
        value = null;
        if (json.ValueKind == JsonValueKind.Null)
        {
            return spec.Nullable;
        }

        switch (spec.Kind)
        {
            case FieldKind.Text or FieldKind.Code or FieldKind.Ref when json.ValueKind == JsonValueKind.String:
                var text = json.GetString()!;
                value = text;
                return spec.Kind switch
                {
                    FieldKind.Text => text.EnumerateRunes().Count() <= spec.MaxLength &&
                        !text.Any(character => char.IsControl(character) && !(spec.Multiline && character is '\n' or '\r')),
                    FieldKind.Code => Code().IsMatch(text),
                    _ => Uuid().IsMatch(text),
                };
            case FieldKind.Integer or FieldKind.Instant when IsInteger(json):
                var integer = json.GetInt64();
                value = integer;
                return (spec.Kind != FieldKind.Instant || integer >= 0) &&
                    !(integer < spec.Min) && !(integer > spec.Max);
            case FieldKind.Real when json.ValueKind == JsonValueKind.Number:
                var real = json.GetDouble();
                value = real;
                return double.IsFinite(real) && !(real < (double?)spec.Min) && !(real > (double?)spec.Max);
            case FieldKind.Boolean when json.ValueKind is JsonValueKind.True or JsonValueKind.False:
                value = json.GetBoolean();
                return true;
            default:
                return false;
        }
    }

    [GeneratedRegex(@"\A[a-z0-9_]{1,32}\z")]
    private static partial Regex Code();

    [GeneratedRegex(@"\A[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\z")]
    private static partial Regex Uuid();
}
