using Microsoft.OpenApi.Any;
using Microsoft.OpenApi.Models;

namespace Denz.Api.Sync;

// What the OpenAPI extension's attributes cannot express.
internal static class SyncOpenApi
{
    public static void Apply(OpenApiDocument document)
    {
        var schemas = document.Components.Schemas;

        // Any JSON scalar or null. A schema without a type is how OpenAPI 3.0 says that.
        schemas["syncField"].Properties["v"] = new OpenApiSchema
        {
            Nullable = true,
            Description = "The value: a string, number, boolean or null.",
        };
        schemas["syncField"].Properties["t"].Description = "The change time in epoch milliseconds.";

        // These may be empty: the first cursor, and the echo of a rejected row.
        schemas["syncPullResponse"].Properties["nextCursor"].MinLength = null;
        var result = schemas["syncPushResult"].Properties;
        result["type"].MinLength = null;
        result["id"].MinLength = null;

        result["status"].Enum = [new OpenApiString(SyncPushResult.Accepted), new OpenApiString(SyncPushResult.Rejected)];
        result["code"].Description =
            $"Why the row was rejected: {SyncValidator.UnknownType}, {SyncValidator.UnknownField}, " +
            $"{SyncValidator.InvalidId}, {SyncValidator.InvalidValue} or {SyncValidator.TooLarge}.";
    }
}
