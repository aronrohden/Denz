using System.ComponentModel.DataAnnotations;

namespace Denz.Api.Health;

public sealed record HealthResponse(
    [property: Required] string Status,
    [property: Required] string Storage,
    [property: Required] string Version);
