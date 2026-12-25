using System.Net;
using System.Reflection;
using Denz.Api.Account;
using Denz.Api.Pages;
using Denz.Api.Tests.Auth;
using Microsoft.AspNetCore.Http;
using Microsoft.Azure.Functions.Worker;

namespace Denz.Api.Tests.Pages;

public sealed class PublicPagesTests
{
    private const string Email = "GDPR@rohden.dk";
    private const string Link = $"<a href=\"mailto:GDPR@rohden.dk\">{Email}</a>";

    [Fact]
    public async Task TheAccountDeletionPageExplainsBothPathsWhatHappensAndWhen()
    {
        var response = await LoadAsync("AccountDeletionPage", Email);

        Assert.Equal(200, response.Status);
        foreach (var text in new[]
        {
            "<h1>Delete your Denz account</h1>",
            "Denz is an Android app",
            "<h2>In the app</h2>",
            "Profile &gt; Delete account",
            "Sign in again to confirm",
            "keep your data on the phone or remove it",
            "<h2>Without the app</h2>",
            $"from the email address of your account to {Link}",
            "&quot;Delete my Denz account&quot;",
            "reply asking you to confirm",
            "<h2>What is deleted</h2>",
            "All Denz data stored in the cloud",
            "Your sign-in identity, including your email address",
            "<h2>What is kept</h2>",
            "Data on your own devices",
            "A deletion record with an internal account number and dates only. It is removed 30 days after",
            "deletes your cloud data at once",
            "completed within 30 days",
            "<a href=\"/api/privacy\">Privacy policy</a>",
        })
        {
            Assert.Contains(text, response.Body);
        }
    }

    [Fact]
    public async Task ThePrivacyPageCoversEverySectionAndLinksToDeletion()
    {
        var response = await LoadAsync("PrivacyPage", Email);

        Assert.Equal(200, response.Status);
        Assert.Contains("<h1>Denz privacy policy</h1>", response.Body);
        foreach (var heading in new[]
        {
            "Who we are", "What we collect", "Why we collect it", "Where it is stored", "How long we keep it",
            "Who it is shared with", "Ads and tracking", "Your rights", "Children", "Changes", "Contact",
        })
        {
            Assert.Contains($"<h2>{heading}</h2>\n    <p>Draft. Final text provided by the owner.", Lf(response.Body));
        }
        foreach (var text in new[]
        {
            "account email address, training data, body metrics and settings",
            "To sign you in",
            "Microsoft Azure in Sweden Central",
            "Europe data location",
            "Until you delete your account",
            "Microsoft and Google Play",
            "deletion of your data",
            "<a href=\"/api/account-deletion\">how to delete your account</a>",
            $"Write to {Link}.",
        })
        {
            Assert.Contains(text, response.Body);
        }
    }

    [Theory]
    [InlineData("AccountDeletionPage")]
    [InlineData("PrivacyPage")]
    public async Task APageNeedsNoSignInAndHasNoFormScriptOrCookie(string function)
    {
        var response = await LoadAsync(function, Email);

        Assert.True(response.Executed);
        Assert.Equal(200, response.Status);
        Assert.DoesNotContain("<form", response.Body, StringComparison.OrdinalIgnoreCase);
        Assert.DoesNotContain("<script", response.Body, StringComparison.OrdinalIgnoreCase);
        Assert.False(response.Headers.ContainsKey("Set-Cookie"));
        Assert.Equal("text/html; charset=utf-8", response.Headers.ContentType.ToString());
        AssertSecurityHeaders(response);
        Assert.Equal("public, max-age=3600", response.Headers.CacheControl.ToString());
    }

    [Theory]
    [InlineData("AccountDeletionPage")]
    [InlineData("PrivacyPage")]
    public async Task APageIsShownToADeletedAccountWithoutReadingItsRecord(string function)
    {
        using var api = new DenzApiHarness();
        api.FakeDeletions.Stored[DenzApiHarness.UserId] = new DeletionRecord(DateTimeOffset.UnixEpoch, null, null, "app");

        var response = await SendAsync(api, function, $"Bearer {DenzApiHarness.Token()}", new PublicPages(Email));

        Assert.Equal(200, response.Status);
        Assert.Empty(api.FakeDeletions.Reads);
    }

    [Theory]
    [InlineData("AccountDeletionPage", null)]
    [InlineData("AccountDeletionPage", "")]
    [InlineData("AccountDeletionPage", "gdpr.rohden.dk")]
    [InlineData("AccountDeletionPage", "Denz <GDPR@rohden.dk>")]
    [InlineData("AccountDeletionPage", " GDPR@rohden.dk")]
    [InlineData("PrivacyPage", null)]
    [InlineData("PrivacyPage", "")]
    [InlineData("PrivacyPage", "gdpr.rohden.dk")]
    public async Task APageWithoutAValidAddressIsTemporarilyUnavailable(string function, string? contactEmail)
    {
        var response = await LoadAsync(function, contactEmail);

        Assert.Equal(503, response.Status);
        Assert.Contains("This page is temporarily unavailable.", response.Body);
        Assert.DoesNotContain("Denz", response.Body);
        Assert.DoesNotContain("mailto:", response.Body);
        Assert.Equal("no-store", response.Headers.CacheControl.ToString());
        AssertSecurityHeaders(response);
    }

    [Theory]
    [InlineData("AccountDeletionPage", "\"<script>alert(1)</script>\"@example.com")]
    [InlineData("PrivacyPage", "\"<script>alert(1)</script>\"@example.com")]
    [InlineData("AccountDeletionPage", "a'b&c?subject=x#y@example.com")]
    [InlineData("PrivacyPage", "a'b&c?subject=x#y@example.com")]
    public async Task TheContactAddressIsEncodedAsTextAndInTheLink(string function, string contactEmail)
    {
        var response = await LoadAsync(function, contactEmail);

        Assert.Equal(200, response.Status);
        var at = contactEmail.LastIndexOf('@');
        Assert.Contains(
            $"<a href=\"mailto:{Uri.EscapeDataString(contactEmail[..at])}@example.com\">{WebUtility.HtmlEncode(contactEmail)}</a>",
            response.Body);
        Assert.DoesNotContain(contactEmail, response.Body);
        Assert.DoesNotContain("<script", response.Body, StringComparison.OrdinalIgnoreCase);
    }

    // The host refuses every other method, which the host smoke proves.
    [Theory]
    [InlineData(typeof(AccountDeletionPageFunction), "account-deletion")]
    [InlineData(typeof(PrivacyPageFunction), "privacy")]
    public void APageTriggerIsAnonymousGetAndHeadOnly(Type function, string route)
    {
        var trigger = function.GetMethod("Run")!.GetParameters()[0].GetCustomAttribute<HttpTriggerAttribute>()!;

        Assert.Equal(AuthorizationLevel.Anonymous, trigger.AuthLevel);
        Assert.Equal(["get", "head"], trigger.Methods!);
        Assert.Equal(route, trigger.Route);
    }

    private static async Task<DenzApiHarness.Response> LoadAsync(string function, string? contactEmail)
    {
        using var api = new DenzApiHarness();
        return await SendAsync(api, function, null, new PublicPages(contactEmail));
    }

    private static Task<DenzApiHarness.Response> SendAsync(
        DenzApiHarness api, string function, string? authorization, PublicPages pages) =>
        api.SendAsync(function, authorization, null, (request, _) => Task.FromResult<IResult>(function switch
        {
            "AccountDeletionPage" => new AccountDeletionPageFunction(pages).Run(request),
            "PrivacyPage" => new PrivacyPageFunction(pages).Run(request),
            _ => throw new ArgumentOutOfRangeException(nameof(function)),
        }));

    private static void AssertSecurityHeaders(DenzApiHarness.Response response)
    {
        Assert.Equal(
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
            response.Headers.ContentSecurityPolicy.ToString());
        Assert.Equal("nosniff", response.Headers.XContentTypeOptions.ToString());
        Assert.Equal("no-referrer", response.Headers["Referrer-Policy"].ToString());
    }

    private static string Lf(string text) => text.Replace("\r\n", "\n", StringComparison.Ordinal);
}
