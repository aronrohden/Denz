using System.ComponentModel.DataAnnotations;

namespace Denz.Api.Sync;

// One item on the wire and in the merge. A value is null, a string, a long, a double or a bool.
public sealed record SyncRow(
    [property: Required] string Type,
    [property: Required] string Id,
    [property: Required] long CreatedAt,
    [property: Required] long? DeletedAt,
    [property: Required] Dictionary<string, SyncField> Fields);

// V is the value and T its change time in epoch milliseconds; the names are the wire names.
public sealed record SyncField(
    [property: Required] object? V,
    [property: Required] long T);
