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

// The three Graph calls of the deletion procedure, against the external tenant.
public sealed class GraphDirectory(HttpClient client, TokenCredential credential, string issuer, TimeSpan replicationDelay)
{
    private const string Origin = "https://graph.microsoft.com/v1.0/";
    private const int PurgeAttempts = 5;
    private AccessToken token;

    public async Task<IReadOnlyList<string>> FindUsersAsync(string email, CancellationToken cancellationToken)
    {
        var literal = email.Replace("'", "''");
        var users = await QueryUsersAsync(
            $"identities/any(i:i/issuerAssignedId eq '{literal}' and i/issuer eq '{issuer}')", cancellationToken);
        return users.Count > 0 ? users : await QueryUsersAsync($"mail eq '{literal}'", cancellationToken);
    }

    // Deletes the user and then purges it from the recycle bin. A user that is not found counts as removed.
    // False when a user that was just deleted never showed up in the recycle bin.
    public async Task<bool> RemoveUserAsync(string objectId, CancellationToken cancellationToken)
    {
        var id = Uri.EscapeDataString(objectId);
        var deleted = await DeleteAsync($"users/{id}", cancellationToken);
        for (var attempt = 1; ; attempt++)
        {
            if (await DeleteAsync($"directory/deletedItems/{id}", cancellationToken) || !deleted)
            {
                return true;
            }
            if (attempt == PurgeAttempts)
            {
                return false;
            }
            // Graph replicates a deletion with a delay.
            await Task.Delay(replicationDelay * attempt, cancellationToken);
        }
    }

    private async Task<List<string>> QueryUsersAsync(string filter, CancellationToken cancellationToken)
    {
        using var response = await SendAsync(
            HttpMethod.Get, $"users?$filter={Uri.EscapeDataString(filter)}&$select=id", cancellationToken);
        if (!response.IsSuccessStatusCode)
        {
            throw await FailureAsync(response, cancellationToken);
        }

        using var json = JsonDocument.Parse(await response.Content.ReadAsStringAsync(cancellationToken));
        if (json.RootElement.TryGetProperty("@odata.nextLink", out _))
        {
            throw new InvalidDataException("More users than one page.");
        }
        return [.. json.RootElement.GetProperty("value").EnumerateArray()
            .Select(user => user.GetProperty("id").GetGuid().ToString())];
    }

    // False when there was nothing to delete.
    private async Task<bool> DeleteAsync(string path, CancellationToken cancellationToken)
    {
        using var response = await SendAsync(HttpMethod.Delete, path, cancellationToken);
        if (response.StatusCode == HttpStatusCode.NotFound)
        {
            return false;
        }
        return response.IsSuccessStatusCode ? true : throw await FailureAsync(response, cancellationToken);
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
