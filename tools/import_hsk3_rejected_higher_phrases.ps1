param(
    [string]$SourcePath = "$PSScriptRoot\..\HSK-3 фразы.txt",
    [string]$SeedPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk_seed.json",
    [string]$AssetsPath = "$PSScriptRoot\..\android\app\src\main\assets"
)

$ErrorActionPreference = 'Stop'

# These records are either elliptical, malformed in the source, or are already
# deliberately excluded from the HSK-3 pack.  They are not suitable as an
# independent sentence-order exercise at any level.
$excludedChinese = [System.Collections.Generic.HashSet[string]]::new([string[]]@(
    '晚上房间里开灯。', '他学习越来越好。', '终于完成了。'
))

function ChineseKey([string]$value) {
    return (($value.ToCharArray() | Where-Object { $_ -ge [char]0x3400 -and $_ -le [char]0x9fff }) -join '')
}

$sets = Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json
$cardsByHanzi = @{}
foreach ($set in $sets) {
    if ($set.name -notmatch '^HSK-([1-6])$') { continue }
    $level = [int]$Matches[1]
    foreach ($card in $set.cards) {
        if (-not $cardsByHanzi.ContainsKey($card.hanzi)) {
            $cardsByHanzi[$card.hanzi] = [pscustomobject]@{ card = $card; level = $level }
        }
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
Get-ChildItem -LiteralPath $AssetsPath -Filter '*phrases*.json' | ForEach-Object {
    $root = Get-Content -Raw -LiteralPath $_.FullName | ConvertFrom-Json
    if ($null -ne $root.phrases) {
        foreach ($phrase in $root.phrases) { [void]$existing.Add((ChineseKey $phrase.content)) }
    }
}

$source = Get-Content -Raw -LiteralPath $SourcePath -Encoding UTF8
$matches = [regex]::Matches($source, '(?ms)^\d+\.\s*(.+?)\s*\r?\n\s*([^\r\n]+)\s*\r?\n\s*([^\r\n]+)')
$byLevel = @{ 4 = [System.Collections.Generic.List[object]]::new(); 5 = [System.Collections.Generic.List[object]]::new(); 6 = [System.Collections.Generic.List[object]]::new() }

foreach ($match in $matches) {
    $content = $match.Groups[1].Value.Trim()
    $key = ChineseKey $content
    if ($excludedChinese.Contains($content) -or $existing.Contains($key)) { continue }
    $split = Split-CourseWords $content
    if ($null -eq $split) { continue }
    $level = ($split | ForEach-Object { $cardsByHanzi[$_].level } | Measure-Object -Maximum).Maximum
    if ($level -lt 4) { continue }
    $level = [int]$level
    if (-not $byLevel.ContainsKey($level)) { throw "Unsupported target HSK-$level for '$content'" }
    $translation = ($match.Groups[3].Value -replace '\s*\*\([^)]*\)\*\s*$', '').Trim()
    $cardKeys = [System.Collections.Generic.List[object]]::new()
    foreach ($word in $split) {
        $entry = $cardsByHanzi[$word]
        if ($null -eq $entry) { throw "Missing card for '$word' in '$content'" }
        $cardKeys.Add([ordered]@{ hanzi = $word; pinyin = $entry.card.pinyin })
    }
    $byLevel[$level].Add([ordered]@{
        textKey = ''
        number = 1
        content = $content
        pinyin = $match.Groups[2].Value.Trim()
        translation = $translation
        construction = 'Дополнительная фраза из проверенного источника HSK-3; распределена по фактическому уровню слов'
        cardKeys = @($cardKeys)
        exerciseTypes = @('SENTENCE_ORDER')
    })
    [void]$existing.Add($key)
}

foreach ($level in 4..6) {
    $phrases = $byLevel[$level]
    for ($i = 0; $i -lt $phrases.Count; $i++) { $phrases[$i].textKey = ('H3_HIGHER_H{0}_{1:D3}' -f $level, ($i + 1)) }
    $root = [ordered]@{
        format = "hanzi-hsk$level-source-phrases"
        version = 1
        source = 'HSK-3 фразы.txt'
        phrases = $phrases
    }
    $output = Join-Path $AssetsPath "hsk$level`_hsk3_rejected_phrases.json"
    [System.IO.File]::WriteAllText($output, ($root | ConvertTo-Json -Depth 8), [System.Text.UTF8Encoding]::new($false))
    Write-Output "HSK-$level : $($phrases.Count) phrases -> $output"
}
