using System.ComponentModel.DataAnnotations;

namespace Denz.Api.Me;

public sealed record MeResponse(
    [property: Required] string UserId,
    [property: Required] bool HasCloudData);
