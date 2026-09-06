param(
    [string]$SourcePath = "$PSScriptRoot\..\HSK-3 фразы.txt",
    [string]$SeedPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk_seed.json",
    [string]$OutputPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk3_source_phrases.json"
)

$ErrorActionPreference = 'Stop'

# Avoid examples that are too elliptical or grammatically incomplete when they
# are shown without a dialogue context.
$excludedChinese = [System.Collections.Generic.HashSet[string]]::new([string[]]@(
    '晚上房间里开灯。', '他学习越来越好。', '终于完成了。'
))

$sets = Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json
$courseCards = @($sets | Where-Object { $_.name -in @('HSK-1', 'HSK-2', 'HSK-3') } | ForEach-Object { $_.cards })
$cardsByHanzi = @{}
foreach ($card in $courseCards) {
    if (-not $cardsByHanzi.ContainsKey($card.hanzi)) { $cardsByHanzi[$card.hanzi] = $card }
}
$words = $cardsByHanzi.Keys | Sort-Object Length -Descending

function ChineseKey([string]$value) {
    return (($value.ToCharArray() | Where-Object { $_ -ge [char]0x3400 -and $_ -le [char]0x9fff }) -join '')
}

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

$source = Get-Content -Raw -LiteralPath $SourcePath -Encoding UTF8
$matches = [regex]::Matches($source, '(?ms)^\d+\.\s*(.+?)\s*\r?\n\s*([^\r\n]+)\s*\r?\n\s*([^\r\n]+)')

$existing = [System.Collections.Generic.HashSet[string]]::new()
@('hsk1_phrases_seed.json', 'hsk1_context_pack_01.json', 'hsk1_source_phrases.json', 'hsk2_source_phrases.json', 'hsk_phrases_seed.json', 'hsk_context_exercises_seed.json', 'hsk3_context_pack_01.json') |
    ForEach-Object {
        $path = Join-Path (Split-Path $OutputPath) $_
        if (Test-Path -LiteralPath $path) {
            $root = Get-Content -Raw -LiteralPath $path | ConvertFrom-Json
            foreach ($phrase in $root.phrases) { [void]$existing.Add((ChineseKey $phrase.content)) }
        }
    }

$phrases = [System.Collections.Generic.List[object]]::new()
foreach ($match in $matches) {
    $content = $match.Groups[1].Value.Trim()
    $pinyin = $match.Groups[2].Value.Trim()
    $translation = ($match.Groups[3].Value -replace '\s*\*\([^)]*\)\*\s*$', '').Trim()
    $key = ChineseKey $content
    if ($excludedChinese.Contains($content) -or $existing.Contains($key)) { continue }
    $split = Split-CourseWords $content
    if ($null -eq $split) { continue }

    $index = $phrases.Count + 1
    $phrases.Add([ordered]@{
        textKey = ('H3_SOURCE_{0:D3}' -f $index)
        number = 1
        content = $content
        pinyin = $pinyin
        translation = $translation
        construction = 'Дополнительная фраза HSK-3 из проверенного источника'
        cardKeys = @($split | ForEach-Object { [ordered]@{ hanzi = $_; pinyin = $cardsByHanzi[$_].pinyin } })
        exerciseTypes = @('SENTENCE_ORDER')
    })
    [void]$existing.Add($key)
}

$root = [ordered]@{
    format = 'hanzi-hsk3-source-phrases'
    version = 1
    source = 'HSK-3 фразы.txt'
    phrases = $phrases
}
[System.IO.File]::WriteAllText($OutputPath, ($root | ConvertTo-Json -Depth 8), [System.Text.UTF8Encoding]::new($false))
Write-Output "Generated $($phrases.Count) unique HSK-3 phrases in $OutputPath"
