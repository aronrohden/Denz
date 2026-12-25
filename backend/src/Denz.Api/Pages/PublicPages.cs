using System.Net;
using System.Net.Mail;
using System.Text;
using Microsoft.AspNetCore.Http;

namespace Denz.Api.Pages;

// The two public pages. The configured contact address is the only thing inserted into them.
public sealed class PublicPages
{
    private const string Placeholder = "{{contactEmail}}";

    private const string Unavailable =
        "<!DOCTYPE html><html lang=\"en\"><title>Temporarily unavailable</title><p>This page is temporarily unavailable.</p></html>";

    public PublicPages(string? contactEmail)
    {
        // Comparing with the parsed address refuses display names and surrounding text.
        if (!MailAddress.TryCreate(contactEmail, out var address) || address.Address != contactEmail) return;

        var at = contactEmail.LastIndexOf('@');
        var target = $"{Uri.EscapeDataString(contactEmail[..at])}@{Uri.EscapeDataString(contactEmail[(at + 1)..])}";
        var link = $"<a href=\"mailto:{target}\">{WebUtility.HtmlEncode(contactEmail)}</a>";
        AccountDeletion = Load("account-deletion").Replace(Placeholder, link, StringComparison.Ordinal);
        Privacy = Load("privacy").Replace(Placeholder, link, StringComparison.Ordinal);
    }

    // Null without a valid contact address: a page without it is never shown.
    public string? AccountDeletion { get; }

    public string? Privacy { get; }

    public static IResult Respond(HttpRequest request, string? page)
    {
        var headers = request.HttpContext.Response.Headers;
        headers.ContentSecurityPolicy =
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
        headers.XContentTypeOptions = "nosniff";
        headers["Referrer-Policy"] = "no-referrer";
        headers.CacheControl = page is null ? "no-store" : "public, max-age=3600";
        return Results.Content(page ?? Unavailable, "text/html; charset=utf-8", Encoding.UTF8,
            page is null ? StatusCodes.Status503ServiceUnavailable : StatusCodes.Status200OK);
    }

    private static string Load(string name)
    {
        using var stream = typeof(PublicPages).Assembly.GetManifestResourceStream($"pages/{name}.html")!;
        using var reader = new StreamReader(stream);
        return reader.ReadToEnd();
    }
}
