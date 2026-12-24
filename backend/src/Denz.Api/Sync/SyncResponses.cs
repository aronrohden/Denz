using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace Denz.Api.Sync;

// Describes the push body for the API contract; SyncValidator parses it strictly.
public sealed record SyncPushRequest(
    [property: Required] List<SyncRow> Rows);

public sealed record SyncPushResult(
    [property: Required] string Type,
    [property: Required] string Id,
    [property: Required] string Status,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? Code,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] SyncRow? Row)
{
    public const string Accepted = "accepted";
    public const string Rejected = "rejected";
}

public sealed record SyncPushResponse(
    [property: Required] List<SyncPushResult> Results,
    [property: Required] long ServerTime,
    [property: Required] string RegistryVersion);

public sealed record SyncPullResponse(
    [property: Required] List<SyncRow> Rows,
    [property: Required] string NextCursor,
    [property: Required] bool HasMore,
    [property: Required] long ServerTime);
