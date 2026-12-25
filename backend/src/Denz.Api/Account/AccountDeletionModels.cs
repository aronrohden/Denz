using System.ComponentModel.DataAnnotations;
using System.Text.Json.Serialization;

namespace Denz.Api.Account;

public sealed record AccountDeletionRequest([property: Required] string Confirm);

public sealed record AccountDeletionResponse(
    [property: Required] string Status,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? Identity);
