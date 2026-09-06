param(
    [string]$SourcePath = "$PSScriptRoot\..\HSK-4 фразы.txt",
    [string]$SeedPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk_seed.json",
    [string]$OutputPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk4_source_phrases.json"
)

$ErrorActionPreference = 'Stop'

function ChineseKey([string]$value) {
    return (($value.ToCharArray() | Where-Object { $_ -ge [char]0x3400 -and $_ -le [char]0x9fff }) -join '')
}

$sets = Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json
$cardsByHanzi = @{}
foreach ($set in $sets | Where-Object { $_.name -in @('HSK-1', 'HSK-2', 'HSK-3', 'HSK-4') }) {
    foreach ($card in $set.cards) {
        if (-not $cardsByHanzi.ContainsKey($card.hanzi)) { $cardsByHanzi[$card.hanzi] = $card }
    }
}
$words = $cardsByHanzi.Keys | Sort-Object Length -Descending

function Split-CourseWords([string]$content) {
    $text = ChineseKey $content
    if ([string]::IsNullOrWhiteSpace($text)) { return $null }
    $result = [System.Collections.Generic.List[string]]::new()
    $position = 0
    while ($position -lt $text.Length) {
        $word = $words | Where-Object { $text.Substring($position).StartsWith($_) } | Select-Object -First 1
        if ($null -eq $word) { return $null }
        $result.Add($word)
        $position += $word.Length
    }
    return $result
}

$existing = [System.Collections.Generic.HashSet[string]]::new()
Get-ChildItem -LiteralPath (Split-Path $OutputPath) -Filter '*.json' | ForEach-Object {
    try { $root = Get-Content -Raw -LiteralPath $_.FullName | ConvertFrom-Json } catch { return }
    if ($null -eq $root.phrases) { return }
    foreach ($phrase in $root.phrases) {
        if ($null -ne $phrase.content) { [void]$existing.Add((ChineseKey $phrase.content)) }
    }
}

$source = Get-Content -Raw -LiteralPath $SourcePath -Encoding UTF8
$matches = [regex]::Matches($source, '(?ms)^\d+\.\s*(.+?)\s*\r?\n\s*([^\r\n]+)\s*\r?\n\s*([^\r\n]+)')
$phrases = [System.Collections.Generic.List[object]]::new()
foreach ($match in $matches) {
    $content = $match.Groups[1].Value.Trim()
    $key = ChineseKey $content
    if ($existing.Contains($key)) { continue }
    $split = Split-CourseWords $content
    if ($null -eq $split) { continue }
    $cardKeys = [System.Collections.Generic.List[object]]::new()
    foreach ($word in $split) { $cardKeys.Add([ordered]@{ hanzi = $word; pinyin = $cardsByHanzi[$word].pinyin }) }
    $phrases.Add([ordered]@{
        textKey = ('H4_SOURCE_{0:D3}' -f ($phrases.Count + 1))
        number = 1
        content = $content
        pinyin = $match.Groups[2].Value.Trim()
        translation = ($match.Groups[3].Value -replace '\s*\*\([^)]*\)\*\s*$', '').Trim()
        construction = 'Дополнительная фраза HSK-4 из проверенного источника'
        cardKeys = @($cardKeys)
        exerciseTypes = @('SENTENCE_ORDER')
    })
    [void]$existing.Add($key)
}

$root = [ordered]@{
    format = 'hanzi-hsk4-source-phrases'
    version = 1
    source = 'HSK-4 фразы.txt'
    phrases = $phrases
}
[System.IO.File]::WriteAllText($OutputPath, ($root | ConvertTo-Json -Depth 8), [System.Text.UTF8Encoding]::new($false))
Write-Output "Generated $($phrases.Count) unique HSK-4 phrases in $OutputPath"
