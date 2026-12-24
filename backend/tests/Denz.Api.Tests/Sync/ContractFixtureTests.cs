using System.Runtime.CompilerServices;
using System.Text.Encodings.Web;
using System.Text.Json;
using Denz.Api.Sync;
using Denz.Api.Tests.Health;
using static Denz.Api.Tests.Sync.SyncTestData;

namespace Denz.Api.Tests.Sync;

// backend/contracts/fixtures/sync holds what the real endpoints accept and answer. The app's tests read the
// same files. After an intended change, run this test with DENZ_UPDATE_FIXTURES=1 and commit the files.
[Collection(SyncStorage.Name)]
public sealed class ContractFixtureTests(AzuriteFixture azurite)
{
    private static readonly JsonSerializerOptions Readable =
        new() { WriteIndented = true, NewLine = "\n", Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping };

    [Fact]
    public async Task PushAndPullMatchTheCommittedFixtures()
    {
        using var account = new SyncEndpointHarness(azurite.ExistingTable);
        var at = account.Time.Milliseconds - 60_000;
        var request = Body(
            Row("user_profile", "self", ("display_name", "Aron", at)) with { CreatedAt = at },
            Deleted("user_preferences", "self", at) with { CreatedAt = at },
            new SyncRow("future_type", "0f8fad5b-d9cb-469f-a165-70867728950e", at, null, new()
            {
                ["text"] = new("lb", at),
                ["number"] = new(72.5, at),
                ["flag"] = new(true, at),
                ["nothing"] = new(null, at),
            }));

        var push = await account.PushRawAsync(request);
        var pull = await account.PullRawAsync();

        Assert.Equal((200, 200), (push.Status, pull.Status));
        AssertFixture("push-request.json", request);
        AssertFixture("push-response.json", push.Body);
        AssertFixture("pull-response.json", pull.Body);
    }

    private static void AssertFixture(string name, string json, [CallerFilePath] string source = "")
    {
        using var document = JsonDocument.Parse(json);
        var actual = JsonSerializer.Serialize(document.RootElement, Readable) + "\n";
        if (Environment.GetEnvironmentVariable("DENZ_UPDATE_FIXTURES") == "1")
        {
            var path = Path.GetFullPath(Path.Combine(source, "../../../../contracts/fixtures/sync", name));
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            File.WriteAllText(path, actual);
            return;
        }
        Assert.Equal(Contract($"fixtures/sync/{name}").ReplaceLineEndings("\n"), actual);
    }
}
