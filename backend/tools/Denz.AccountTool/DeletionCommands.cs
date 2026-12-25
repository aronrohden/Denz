using System.Net.Mail;
using Azure;
using Azure.Identity;
using Denz.Api.Account;

namespace Denz.AccountTool;

public sealed class DeletionCommands(
    DeletionRecords records, IAccountEraser eraser, GraphDirectory directory, TimeProvider time, TextWriter output)
{
    public const int Done = 0;
    public const int Failed = 1;
    public const int Overdue = 2;

    private static readonly TimeSpan Warning = TimeSpan.FromDays(21);
    private static readonly TimeSpan Retention = TimeSpan.FromDays(30);

    public async Task<int> RunAsync(string[] args, CancellationToken cancellationToken)
    {
        try
        {
            return args switch
            {
                ["pending"] => await PendingAsync(cancellationToken),
                ["complete"] => await CompleteAllAsync(cancellationToken),
                ["request", "--email", var email] => await RequestAsync(email, cancellationToken),
                ["prune"] => await PruneAsync(cancellationToken),
                _ => Usage(),
            };
        }
        catch (Exception exception)
        {
            // Only the kind of failure: messages can carry request details.
            output.WriteLine($"Stopped: {Describe(exception)}. Correct the cause and run the command again.");
            return Failed;
        }
    }

    private async Task<int> PendingAsync(CancellationToken cancellationToken)
    {
        var pending = await ListPendingAsync(cancellationToken);
        var overdue = false;
        foreach (var (objectId, record) in pending)
        {
            var age = time.GetUtcNow() - record.RequestedAt;
            overdue |= age > Warning;
            output.WriteLine(
                $"{objectId}  requested {record.RequestedAt.UtcDateTime:yyyy-MM-dd HH:mm}Z  {age.Days} days  {record.Source}");
        }
        output.WriteLine($"Pending deletions: {pending.Length}.");
        if (overdue)
        {
            output.WriteLine($"Older than {Warning.Days} days: run complete now.");
        }
        return overdue ? Overdue : Done;
    }

    private async Task<int> CompleteAllAsync(CancellationToken cancellationToken)
    {
        var pending = await ListPendingAsync(cancellationToken);
        foreach (var (objectId, record) in pending)
        {
            await CompleteAsync(objectId, record, cancellationToken);
        }
        output.WriteLine($"Completed: {pending.Length}.");
        return Done;
    }

    private async Task<int> RequestAsync(string email, CancellationToken cancellationToken)
    {
        if (!MailAddress.TryCreate(email, out var address) || address.Address != email)
        {
            output.WriteLine("Not an email address.");
            return Failed;
        }

        var users = await directory.FindUsersAsync(email, cancellationToken);
        if (users.Count != 1)
        {
            output.WriteLine(users.Count == 0
                ? "No account exists for this address. Nothing was deleted."
                : "Several accounts match this address. Nothing was deleted.");
            return Failed;
        }

        var record = await records.RequestAsync(users[0], "email", time.GetUtcNow(), cancellationToken);
        await CompleteAsync(users[0], record, cancellationToken);
        return Done;
    }

    private async Task<int> PruneAsync(CancellationToken cancellationToken)
    {
        var expired = (await records.ListAsync(cancellationToken))
            .Where(entry => time.GetUtcNow() - entry.Record.IdentityDeletedAt > Retention)
            .ToArray();
        foreach (var (objectId, _) in expired)
        {
            await records.DeleteAsync(objectId, cancellationToken);
        }
        output.WriteLine($"Pruned deletion records: {expired.Length}.");
        return Done;
    }

    private async Task<(string ObjectId, DeletionRecord Record)[]> ListPendingAsync(CancellationToken cancellationToken) =>
    [
        .. (await records.ListAsync(cancellationToken))
            .Where(entry => entry.Record.IdentityDeletedAt is null)
            .OrderBy(entry => entry.Record.RequestedAt),
    ];

    private async Task CompleteAsync(string objectId, DeletionRecord record, CancellationToken cancellationToken)
    {
        output.WriteLine($"{objectId}: deleting cloud data, then the sign-in identity.");
        // Also when the data was deleted before: a write racing the deletion may have landed since.
        await eraser.EraseAsync(objectId, TimeSpan.MaxValue, cancellationToken);
        if (record.DataDeletedAt is null)
        {
            await records.SetDataDeletedAsync(objectId, time.GetUtcNow(), cancellationToken);
        }
        if (!await directory.RemoveUserAsync(objectId, cancellationToken))
        {
            output.WriteLine($"{objectId}: the recycle bin did not list the deleted user. Check it in the admin center.");
        }
        await records.SetIdentityDeletedAsync(objectId, time.GetUtcNow(), cancellationToken);
        output.WriteLine($"{objectId}: identity removed.");
    }

    private int Usage()
    {
        output.WriteLine("Commands: pending | complete | request --email <address> | prune");
        return Failed;
    }

    private static string Describe(Exception exception) => exception switch
    {
        AuthenticationFailedException => "sign-in failed; run az login for both tenants (see AGENTS.md)",
        GraphException graph => $"Graph answered {(int)graph.Status} {graph.Code}",
        RequestFailedException storage => $"table storage answered {storage.Status} {storage.ErrorCode}",
        HttpRequestException => "a service could not be reached",
        _ => $"unexpected {exception.GetType().Name}",
    };
}
