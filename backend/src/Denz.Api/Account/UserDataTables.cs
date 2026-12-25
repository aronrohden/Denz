using Denz.Api.Sync;

namespace Denz.Api.Account;

// Every table with a partition per account. Account deletion erases these.
public static class UserDataTables
{
    public static IReadOnlyList<string> Names { get; } = [UserPartitionStore.TableName];
}
