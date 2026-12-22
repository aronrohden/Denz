using System.Net;
using System.Net.Sockets;
using Azure.Core.Pipeline;
using Azure.Data.Tables;

namespace Denz.Api.Storage;

internal static class LocalTableStorage
{
    private const string Account = "devstoreaccount1";
    // Public Azurite development key, never read a key or a destination from arbitrary settings.
    private const string DevelopmentKey =
        "Eby8vdM02xNOcqFlqUwJPLlmEtlCDXJ1OUzFT50uSRZ6IFsuFq2UVErCz4I6tq/K1SZFPTOtr/KBHBeksoGMGw==";
    internal static HttpClientTransport Transport { get; } = new(new SocketsHttpHandler
    {
        UseProxy = false,
        AllowAutoRedirect = false,
        UseCookies = false,
        ConnectCallback = (context, token) => ConnectAsync(context.DnsEndPoint.Port, token),
    });

    public static bool TryGetPort(string? connection, out int port)
    {
        if (connection == "UseDevelopmentStorage=true")
        {
            port = 10002;
            return true;
        }

        // The contract host supplies all three private ports. Accept its exact format only.
        port = 0;
        var parts = connection?.Split(';');
        return parts is ["DefaultEndpointsProtocol=http", "AccountName=" + Account,
            "AccountKey=" + DevelopmentKey, var blob, var queue, var table] &&
            TryPort(blob, "Blob", out _) && TryPort(queue, "Queue", out _) && TryPort(table, "Table", out port);
    }

    private static bool TryPort(string setting, string service, out int port)
    {
        port = 0;
        var prefix = $"{service}Endpoint=http://127.0.0.1:";
        return setting.StartsWith(prefix, StringComparison.Ordinal) &&
            int.TryParse(setting[prefix.Length..].Split('/')[0], out port) &&
            port is > 0 and <= 65535 && setting == $"{prefix}{port}/{Account}";
    }

    internal static TableServiceClient Create(int port, TableClientOptions options)
    {
        options.Transport = Transport;
        return new TableServiceClient(new Uri($"http://127.0.0.1:{port}/{Account}"),
            new TableSharedKeyCredential(Account, DevelopmentKey), options);
    }

    // Verify the listener without authorization on the very socket that will carry
    // signed requests. Recheck after every reconnect, including fixture teardown.
    internal static async ValueTask<Stream> ConnectAsync(int port, CancellationToken token)
    {
        var socket = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
        try
        {
            await socket.ConnectAsync(IPAddress.Loopback, port, token);
            using var probe = new HttpClient(new SocketsHttpHandler
            {
                UseProxy = false,
                AllowAutoRedirect = false,
                ConnectCallback = (_, _) => ValueTask.FromResult<Stream>(new NetworkStream(socket, ownsSocket: false)),
            })
            {
                MaxResponseContentBufferSize = 4096,
            };
            using var response = await probe.GetAsync($"http://127.0.0.1:{port}/{Account}/Tables", token);
            if (response.StatusCode != HttpStatusCode.Forbidden ||
                response.Headers.Server.ToString() != "Azurite-Table/3.38.0" ||
                !response.Headers.TryGetValues("x-ms-error-code", out var errors) ||
                !errors.SequenceEqual(["AuthorizationFailure"]) ||
                !response.Headers.TryGetValues("x-ms-request-id", out var ids) ||
                !Guid.TryParse(ids.FirstOrDefault(), out _))
            {
                throw new IOException("Expected a local Azurite Table service.");
            }

            return new NetworkStream(socket, ownsSocket: true);
        }
        catch
        {
            socket.Dispose();
            throw;
        }
    }
}
