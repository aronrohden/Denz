#requires -Version 5.1

# Same lexical boundaries as forbidden-resources.ps1, retaining offsets and brace
# depth so a mutation cannot cross into another declaration.
$sourceToken = [regex]@'
(?mx)
    \G (?:
      \s+ | \#[^\r\n]* | //[^\r\n]* | /\*(?s:.*?)\*/
    | (?<token> <<-?[ \t]*(?<delimiter>[\w-]+)[ \t]*\r?\n(?s:.*?)^[ \t]*\k<delimiter>[ \t]*\r?$ )
    | (?<token> [\p{L}\p{Nl}_][\p{L}\p{Nl}\p{M}\p{Nd}\p{Pc}-]* | \S )
    )
'@
$sourceMarker = [regex]'\\[\s\S]|\$\$\{|%%\{|\$\{|%\{|"'

function Get-HclStringEnd {
    param([string]$Text, [int]$Position)

    while ($Position -lt $Text.Length) {
        $marker = $sourceMarker.Match($Text, $Position)
        if (!$marker.Success) { break }
        $Position = $marker.Index + $marker.Length
        if ($marker.Value -ceq '"') { return $Position }
        if ($marker.Value -notin '${', '%{') { continue }

        $depth = 1
        while ($depth -gt 0 -and $Position -lt $Text.Length) {
            $part = $sourceToken.Match($Text, $Position)
            $Position += $part.Length
            switch ($part.Groups['token'].Value) {
                '"' { $Position = Get-HclStringEnd $Text $Position }
                '{' { $depth++ }
                '}' { $depth-- }
            }
        }
    }
    throw 'Unterminated HCL template.'
}

function Get-HclSourceToken {
    param([string]$Text)

    $depth = 0
    for ($position = 0; $position -lt $Text.Length;) {
        $match = $sourceToken.Match($Text, $position)
        $position += $match.Length
        $part = $match.Groups['token']
        if (!$part.Success) { continue }
        if ($part.Value -ceq '"') { $position = Get-HclStringEnd $Text $position }
        if ($part.Value -ceq '}') { $depth-- }
        [pscustomobject]@{
            Index = $part.Index
            Depth = $depth
            Value = $Text.Substring($part.Index, $position - $part.Index)
        }
        if ($part.Value -ceq '{') { $depth++ }
    }
    if ($depth -ne 0) { throw 'Unbalanced HCL braces.' }
}
