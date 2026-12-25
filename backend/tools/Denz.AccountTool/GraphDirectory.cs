using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using Azure.Core;

namespace Denz.AccountTool;

public sealed class GraphException(HttpStatusCode status, string? code) : Exception("Graph request failed.")
{
    public HttpStatusCode Status => status;
    public string? Code => code;
}

// What a user found by its id may be: only a customer is deleted, and Gone has nothing left to check.
public enum UserKind { Customer, Gone, Operator, RoleHolder, NoLocalIdentity }

public enum Removal { Removed, NotFound, Unconfirmed }

// The Graph calls of the deletion procedure, against the external tenant.
public sealed class GraphDirectory(HttpClient client, TokenCredential credential, string issuer, TimeSpan replicationDelay)
{
    private const string Origin = "https://graph.microsoft.com/v1.0/";
    private const int PurgeAttempts = 5;
    private AccessToken token;
    private Guid? operatorId;

    public async Task<IReadOnlyList<string>> FindUsersAsync(string email, CancellationToken cancellationToken)
    {
        var literal = email.Replace("'", "''");
        var users = await QueryUsersAsync(
            $"identities/any(i:i/issuerAssignedId eq '{literal}' and i/issuer eq '{issuer}')", cancellationToken);
        return users.Count > 0 ? users : await QueryUsersAsync($"mail eq '{literal}'", cancellationToken);
    }

    // Any read that fails throws, so that nothing is deleted without the answer.
    public async Task<UserKind> InspectAsync(string objectId, CancellationToken cancellationToken)
    {
        if (operatorId is null)
        {
            using var me = await ReadAsync("me?$select=id", cancellationToken);
            operatorId = me.RootElement.GetProperty("id").GetGuid();
        }
        if (operatorId == Guid.Parse(objectId))
        {
            return UserKind.Operator;
        }

        var id = Uri.EscapeDataString(objectId);
        JsonDocument user;
        try
        {
            user = await ReadAsync($"users/{id}?$select=identities", cancellationToken);
        }
        catch (GraphException exception) when (IsGone(exception))
        {
            return UserKind.Gone;
        }

        using (user)
        {
            using var memberships = await ReadAsync($"users/{id}/transitiveMemberOf?$select=id", cancellationToken);
            if (Values(memberships).Any(member =>
                member.GetProperty("@odata.type").GetString() == "#microsoft.graph.directoryRole"))
            {
                return UserKind.RoleHolder;
            }

            // Every user has a userPrincipalName identity of the tenant, so that one says nothing.
            return user.RootElement.GetProperty("identities").EnumerateArray().Any(identity =>
                identity.GetProperty("issuer").GetString() == issuer &&
                identity.GetProperty("signInType").GetString() is not ("federated" or "userPrincipalName"))
                ? UserKind.Customer
                : UserKind.NoLocalIdentity;
        }
    }

    // Deletes the user and then purges it from the recycle bin. Unconfirmed when a user that was just deleted never
    // showed up there, and NotFound when there was neither a user nor a recycle bin entry.
    public async Task<Removal> RemoveUserAsync(string objectId, CancellationToken cancellationToken)
    {
        var id = Uri.EscapeDataString(objectId);
        var deleted = await DeleteAsync($"users/{id}", cancellationToken);
        for (var attempt = 1; ; attempt++)
        {
            if (await DeleteAsync($"directory/deletedItems/{id}", cancellationToken))
            {
                return Removal.Removed;
            }
            if (attempt == PurgeAttempts)
            {
                return deleted ? Removal.Unconfirmed : Removal.NotFound;
            }
            // Graph replicates a deletion with a delay.
            await Task.Delay(replicationDelay * attempt, cancellationToken);
        }
    }

    private async Task<List<string>> QueryUsersAsync(string filter, CancellationToken cancellationToken)
    {
        using var json = await ReadAsync(
            $"users?$filter={Uri.EscapeDataString(filter)}&$select=id", cancellationToken);
        return [.. Values(json).Select(user => user.GetProperty("id").GetGuid().ToString())];
    }

    // A list that goes on is refused: the part not read could change the answer.
    private static JsonElement.ArrayEnumerator Values(JsonDocument json) =>
        json.RootElement.TryGetProperty("@odata.nextLink", out _)
            ? throw new InvalidDataException("More results than one page.")
            : json.RootElement.GetProperty("value").EnumerateArray();

    private async Task<JsonDocument> ReadAsync(string path, CancellationToken cancellationToken)
    {
        using var response = await SendAsync(HttpMethod.Get, path, cancellationToken);
        return response.IsSuccessStatusCode
            ? JsonDocument.Parse(await response.Content.ReadAsStringAsync(cancellationToken))
            : throw await FailureAsync(response, cancellationToken);
    }

    private static bool IsGone(GraphException exception) =>
        exception is { Status: HttpStatusCode.NotFound, Code: "Request_ResourceNotFound" };

    // False when there was nothing to delete.
    private async Task<bool> DeleteAsync(string path, CancellationToken cancellationToken)
    {
        using var response = await SendAsync(HttpMethod.Delete, path, cancellationToken);
        if (response.IsSuccessStatusCode)
        {
            return true;
        }
        var failure = await FailureAsync(response, cancellationToken);
        return IsGone(failure) ? false : throw failure;
    }

    private async Task<HttpResponseMessage> SendAsync(HttpMethod method, string path, CancellationToken cancellationToken)
    {
        if (token.ExpiresOn <= DateTimeOffset.UtcNow.AddMinutes(5))
        {
            token = await credential.GetTokenAsync(
                new TokenRequestContext(["https://graph.microsoft.com/.default"]), cancellationToken);
        }
        using var request = new HttpRequestMessage(method, Origin + path);
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token.Token);
        return await client.SendAsync(request, cancellationToken);
    }

    private static async Task<GraphException> FailureAsync(HttpResponseMessage response, CancellationToken cancellationToken)
    {
        string? code = null;
        try
        {
            using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync(cancellationToken));
            code = json.RootElement.GetProperty("error").GetProperty("code").GetString();
        }
        catch (Exception exception) when (exception is JsonException or KeyNotFoundException or InvalidOperationException)
        {
        }
        return new GraphException(response.StatusCode, code);
    }
}
