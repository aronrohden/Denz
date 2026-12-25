using System.Text.RegularExpressions;
using Denz.Api.Account;
using Denz.Api.Health;

namespace Denz.Api.Tests.Account;

public sealed partial class UserDataTablesTests
{
    // Tables without a partition per account, or that deletion itself needs.
    private static readonly string[] Exempt = [TableStorageProbe.TableName, DeletionRecords.TableName];

    [Fact]
    public void EveryTerraformTableIsErasedOrExempt()
    {
        var defined = TerraformTables(BootstrapSource());

        Assert.Equal(defined.Order(), UserDataTables.Names.Concat(Exempt).Order());
    }

    [Theory]
    [InlineData("""
        resource "azapi_resource" "workouts" {
          type = "Microsoft.Storage/storageAccounts/tableServices/tables@2025-06-01"
          name = "workouts"
        }
        """)]
    [InlineData("""
        resource "azurerm_storage_table" "workouts" {
          name = "workouts"
        }
        """)]
    public void ATableThatIsNotRegisteredIsFound(string added)
    {
        var defined = TerraformTables($"{BootstrapSource()}\n{added}");

        Assert.Equal(["workouts"], defined.Except(UserDataTables.Names).Except(Exempt));
    }

    [Fact]
    public void ATableWithoutALiteralNameIsRefused() => Assert.Throws<InvalidOperationException>(() => TerraformTables("""
        resource "azurerm_storage_table" "workouts" {
          name = each.key
        }
        """));

    private static string BootstrapSource()
    {
        var assembly = typeof(UserDataTablesTests).Assembly;
        return string.Join('\n', assembly.GetManifestResourceNames()
            .Where(name => name.StartsWith("bootstrap/", StringComparison.Ordinal))
            .Select(name =>
            {
                using var reader = new StreamReader(assembly.GetManifestResourceStream(name)!);
                return reader.ReadToEnd();
            }));
    }

    private static string[] TerraformTables(string source) =>
    [
        .. Resource().Matches(source.ReplaceLineEndings("\n"))
            .Where(resource => resource.Groups["type"].Value == "azurerm_storage_table" ||
                resource.Groups["body"].Value.Contains("/tableServices/tables@", StringComparison.Ordinal))
            .Select(resource => LiteralName().Match(resource.Groups["body"].Value) is { Success: true } name
                ? name.Groups[1].Value
                : throw new InvalidOperationException("A table needs a literal name.")),
    ];

    [GeneratedRegex("""^resource "(?<type>[^"]+)" "[^"]+" \{(?<body>.*?)^\}""", RegexOptions.Multiline | RegexOptions.Singleline)]
    private static partial Regex Resource();

    [GeneratedRegex("""^  name\s*=\s*"([a-zA-Z0-9]+)"\s*$""", RegexOptions.Multiline)]
    private static partial Regex LiteralName();
}
