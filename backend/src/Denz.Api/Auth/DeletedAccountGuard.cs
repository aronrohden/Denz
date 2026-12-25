using Denz.Api.Account;
using Denz.Api.Sync;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;
using Microsoft.Azure.Functions.Worker.Middleware;
using Microsoft.Extensions.Logging;

namespace Denz.Api.Auth;

// Refuses an account from the moment its deletion is requested. Runs after AuthenticationMiddleware.
public sealed class DeletedAccountGuard(IDeletionRecords records, ILogger<DeletedAccountGuard> logger)
    : IFunctionsWorkerMiddleware
{
    public async Task Invoke(FunctionContext context, FunctionExecutionDelegate next)
    {
        // Pass-through functions have no signed-in account. Deletion stays open so that it can be repeated.
        if (context.Items.TryGetValue(typeof(DenzUser), out var user) &&
            context.FunctionDefinition.Name != AccountDeletionFunction.Name)
        {
            var http = context.GetHttpContext()!;
            // Never cached, and a storage failure answers 503 instead of letting the request through.
            var result = await SyncHttp.RunAsync(http.Request, logger, async () =>
                await records.FindAsync(((DenzUser)user).ObjectId, http.RequestAborted) is null
                    ? Results.Empty
                    : Results.StatusCode(StatusCodes.Status410Gone));
            if (result != Results.Empty)
            {
                await result.ExecuteAsync(http);
                return;
            }
        }
        await next(context);
    }
}
