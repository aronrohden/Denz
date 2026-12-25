using Azure.Identity;
using Denz.AccountTool;
using Denz.Api.Account;
using Denz.Api.Storage;

// The dev environment. Pinned, because a wrong tenant would answer "not found", which counts as removed.
const string WorkforceTenant = "0b79d738-0b74-4be7-b81d-6f8667f3bce5";
const string ExternalTenant = "f541e620-a16f-45ac-a1eb-a391a6bcd962";
const string Issuer = "ciamdenzdeveu.onmicrosoft.com";

var tables = TableServiceClientFactory.CreateForOwner(
    new AzureCliCredential(new AzureCliCredentialOptions { TenantId = WorkforceTenant }));
using var http = new HttpClient(new SocketsHttpHandler { AllowAutoRedirect = false });
var commands = new DeletionCommands(
    new DeletionRecords(tables.GetTableClient(DeletionRecords.TableName)),
    new AccountEraser([.. UserDataTables.Names.Select(tables.GetTableClient)], TimeProvider.System),
    new GraphDirectory(http, new AzureCliCredential(new AzureCliCredentialOptions { TenantId = ExternalTenant }),
        Issuer, replicationDelay: TimeSpan.FromSeconds(2)),
    TimeProvider.System,
    Console.In,
    Console.Out);
return await commands.RunAsync(args, CancellationToken.None);
