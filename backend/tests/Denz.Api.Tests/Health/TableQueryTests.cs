using System.Diagnostics;
using System.Net;
using System.Text;
using Azure.Core;
using Azure.Core.Pipeline;
using Azure.Identity;
using Denz.Api.Health;
using Denz.Api.Storage;
using Microsoft.AspNetCore.WebUtilities;
using static Denz.Api.Tests.Storage.TableServiceClientFactoryTests;

namespace Denz.Api.Tests.Health;

public sealed class TableQueryTests
{
    [Theory]
    [InlineData(200, "", ClientId)]
    [InlineData(200, "", "e1594a85-617e-4d18-b991-c81924b9c7ae")]
    [InlineData(404, "ResourceNotFound", ClientId)]
    [InlineData(404, "TableNotFound", ClientId)]
    [InlineData(404, "EntityNotFound", ClientId)]
    [InlineData(403, "AuthorizationFailure", ClientId)]
    [InlineData(503, "ServerBusy", ClientId)]
    [InlineData(307, "Redirect", ClientId)]
    [InlineData(0, "Network", ClientId)]
    [InlineData(0, "Stalled", ClientId)]
    [InlineData(0, "SlowCancellation", ClientId)]
    [InlineData(0, "Identity", ClientId)]
    public async Task OneBoundedAuthenticatedRead(int status, string error, string clientId)
    {
        using var handler = new TableHandler(status, error);
        using var transport = new HttpClientTransport(handler);
        var token = new TestCredential(error == "Identity");
        var service = TableServiceClientFactory.Create(ManagedSettings(clientId), id =>
        {
            Assert.Equal(ManagedIdentityId.FromUserAssignedClientId(clientId).ToString(), id.ToString());
            Assert.Contains(clientId, id.ToString());
            return token;
        }, transport);
        Assert.NotNull(service);
        var probe = new TableStorageProbe(service.GetTableClient(TableStorageProbe.TableName));

        var watch = Stopwatch.StartNew();
        var response = status == 200
            ? HealthFunctionTests.AssertResponseAsync(probe, 200, "ok", "ok")
            : HealthFunctionTests.AssertResponseAsync(probe, 503, "degraded", "unavailable");
        await response.WaitAsync(TimeSpan.FromSeconds(4), TestContext.Current.CancellationToken);
        if (error is "Stalled" or "SlowCancellation")
        {
            Assert.InRange(watch.Elapsed, TimeSpan.FromMilliseconds(1800), TimeSpan.FromSeconds(3));
            await handler.Cancelled.Task.WaitAsync(TimeSpan.FromSeconds(1), TestContext.Current.CancellationToken);
        }

        Assert.Equal(1, token.Requests);
        if (error == "Identity")
        {
            Assert.Empty(handler.Requests);
            return;
        }

        var request = Assert.Single(handler.Requests);
        Assert.Equal(HttpMethod.Get, request.Method);
        Assert.Equal("Bearer local-test", request.Headers.Authorization?.ToString());
        var uri = Assert.IsType<Uri>(request.RequestUri);
        Assert.Equal(TableServiceUri + "health()", uri.GetLeftPart(UriPartial.Path));
        var query = QueryHelpers.ParseQuery(uri.Query);
        Assert.Equal(4, query.Count);
        Assert.Equal("application/json;odata=minimalmetadata", query["$format"].ToString());
        Assert.Equal("PartitionKey eq 'health' and RowKey eq 'probe'", query["$filter"].ToString());
        Assert.Equal("1", query["$top"].ToString());
        Assert.Equal("PartitionKey", query["$select"].ToString());
    }

    private sealed class TestCredential(bool fail) : TokenCredential
    {
        public int Requests { get; private set; }

        public override AccessToken GetToken(TokenRequestContext requestContext, CancellationToken cancellationToken)
        {
            Requests++;
            return fail
                ? throw new AuthenticationFailedException("internal identity failure")
                : new AccessToken("local-test", DateTimeOffset.UtcNow.AddHours(1));
        }

        public override ValueTask<AccessToken> GetTokenAsync(TokenRequestContext requestContext, CancellationToken cancellationToken) =>
            ValueTask.FromResult(GetToken(requestContext, cancellationToken));
    }

    private sealed class TableHandler(int status, string error) : HttpMessageHandler
    {
        public List<HttpRequestMessage> Requests { get; } = [];
        public TaskCompletionSource Cancelled { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);

        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            Requests.Add(request);
            if (error == "Network")
            {
                throw new HttpRequestException("internal transport failure");
            }
            if (error is "Stalled" or "SlowCancellation")
            {
                using var registration = cancellationToken.Register(() => Cancelled.TrySetResult());
                await Cancelled.Task;
                if (error == "SlowCancellation")
                {
                    await Task.Delay(TimeSpan.FromMilliseconds(1500), CancellationToken.None);
                }
                cancellationToken.ThrowIfCancellationRequested();
            }

            var json = status == 200
                ? """{"value":[]}"""
                : $$"""{"odata.error":{"code":"{{error}}","message":{"lang":"en","value":"internal account detail"} } }""";
            var response = new HttpResponseMessage((HttpStatusCode)status)
            {
                Content = new StringContent(json, Encoding.UTF8, "application/json"),
            };
            if (status == 200)
            {
                response.Headers.Add("x-ms-continuation-NextPartitionKey", "another-page");
            }
            else if (status == 307)
            {
                response.Headers.Location = new Uri("https://untrusted.example/");
            }
            else
            {
                response.Headers.Add("x-ms-error-code", error);
            }
            return response;
        }
    }
}
