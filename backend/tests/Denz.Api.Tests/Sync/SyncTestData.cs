using System.Text;
using System.Text.Json;
using Denz.Api.Sync;

namespace Denz.Api.Tests.Sync;

internal static class SyncTestData
{
    // Every field kind, which the types registered today do not all use.
    public const string AllKinds = """
        {"types":[
          {"code":"note","singleton":false,"fields":[
            {"name":"title","kind":"text","nullable":true,"maxLength":5},
            {"name":"category","kind":"code","nullable":false},
            {"name":"parent_id","kind":"ref","nullable":true},
            {"name":"reps","kind":"integer","nullable":false,"min":1,"max":10},
            {"name":"weight","kind":"real","nullable":false,"min":0,"max":500},
            {"name":"done","kind":"boolean","nullable":false},
            {"name":"logged_at","kind":"instant","nullable":false},
            {"name":"memo","kind":"text","nullable":true,"maxLength":5,"multiline":true}]},
          {"code":"user_profile","singleton":true,"fields":[
            {"name":"display_name","kind":"text","nullable":true,"maxLength":40}]}]}
        """;

    public static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web);

    public static string NewId() => Guid.NewGuid().ToString("D");

    public static SyncRow Row(string type, string id, params (string Name, object? Value, long Time)[] fields) =>
        new(type, id, 1000, null, fields.ToDictionary(field => field.Name, field => new SyncField(field.Value, field.Time)));

    public static SyncRow Profile(string? name, long time) => Row("user_profile", "self", ("display_name", name, time));

    public static SyncRow Deleted(string type, string id, long deletedAt) =>
        new(type, id, 1000, deletedAt, []);

    public static string Body(params SyncRow[] rows) => JsonSerializer.Serialize(new SyncPushRequest([.. rows]), Json);

    public static CheckedPush Check(SyncTypeRegistry registry, string body) =>
        SyncValidator.Check(registry, Encoding.UTF8.GetBytes(body));

    public static string Text(object value) => JsonSerializer.Serialize(value, Json);

    // The contracts folder, embedded so that isolated copies of the test binaries can read it.
    public static string Contract(string name)
    {
        var assembly = typeof(SyncTestData).Assembly;
        // MSBuild writes the folder separators of the platform that built the tests.
        var resource = assembly.GetManifestResourceNames().Single(resource => resource.Replace('\\', '/') == $"contracts/{name}");
        using var stream = assembly.GetManifestResourceStream(resource)!;
        using var reader = new StreamReader(stream);
        return reader.ReadToEnd();
    }
}

internal sealed class FixedTime(long milliseconds) : TimeProvider
{
    public long Milliseconds { get; set; } = milliseconds;

    public override DateTimeOffset GetUtcNow() => DateTimeOffset.FromUnixTimeMilliseconds(Milliseconds);
}
