using System.Net.Mail;
using Azure;
using Azure.Identity;
using Denz.Api.Account;

namespace Denz.AccountTool;

public sealed class DeletionCommands(
    DeletionRecords records, IAccountEraser eraser, GraphDirectory directory, TimeProvider time, TextReader input,
    TextWriter output)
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
                ["request"] => await RequestAsync(cancellationToken),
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
        // A record key goes into a Graph address, so anything but an object id stops the command first.
        if (!pending.All(entry => Guid.TryParseExact(entry.ObjectId, "D", out _)))
        {
            output.WriteLine("A deletion record has a key that is not an account id. Nothing was deleted.");
            return Failed;
        }

        var completed = 0;
        foreach (var (objectId, record) in pending)
        {
            var kind = await directory.InspectAsync(objectId, cancellationToken);
            if (kind is not (UserKind.Customer or UserKind.Gone))
            {
                Refuse(objectId, kind);
            }
            else if (await CompleteAsync(objectId, record, cancellationToken))
            {
                completed++;
            }
        }
        output.WriteLine($"Completed: {completed}.");
        return completed == pending.Length ? Done : Failed;
    }

    private async Task<int> RequestAsync(CancellationToken cancellationToken)
    {
        // Asked for, so that the address is in no shell history or process list.
        output.WriteLine("Email address of the account:");
        var email = input.ReadLine()?.Trim() ?? "";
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

        var kind = await directory.InspectAsync(users[0], cancellationToken);
        if (kind != UserKind.Customer)
        {
            Refuse(users[0], kind);
            return Failed;
        }

        var record = await records.RequestAsync(users[0], "email", time.GetUtcNow(), cancellationToken);
        return await CompleteAsync(users[0], record, cancellationToken) ? Done : Failed;
    }

    private void Refuse(string objectId, UserKind kind)
    {
        var reason = kind switch
        {
            UserKind.Operator => "it is the signed-in operator",
            UserKind.RoleHolder => "it holds a directory role",
            UserKind.NoLocalIdentity => "it has no local identity of the customer tenant",
            _ => "it no longer exists",
        };
        output.WriteLine($"{objectId}: refused, {reason}. Nothing was deleted.");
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

    // False when the record stays pending. The caller has checked that the account may be deleted.
    private async Task<bool> CompleteAsync(string objectId, DeletionRecord record, CancellationToken cancellationToken)
    {
        output.WriteLine($"{objectId}: deleting cloud data, then the sign-in identity.");
        // Also when the data was deleted before: a write racing the deletion may have landed since.
        await eraser.EraseAsync(objectId, TimeSpan.MaxValue, cancellationToken);
        if (record.DataDeletedAt is null)
        {
            await records.SetDataDeletedAsync(objectId, time.GetUtcNow(), cancellationToken);
        }
        var removal = await directory.RemoveUserAsync(objectId, cancellationToken);
        if (removal == Removal.Unconfirmed)
        {
            output.WriteLine($"{objectId}: the recycle bin did not list the deleted user, so the record stays " +
                "pending. Run complete again.");
            return false;
        }
        await records.SetIdentityDeletedAsync(objectId, time.GetUtcNow(), cancellationToken);
        output.WriteLine(removal == Removal.Removed
            ? $"{objectId}: identity removed."
            : $"{objectId}: identity not found, neither as a user nor in the recycle bin. Recorded as removed; " +
                "check Deleted users in the admin center of the customer tenant.");
        return true;
    }

    private int Usage()
    {
        output.WriteLine("Commands: pending | complete | request | prune");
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
