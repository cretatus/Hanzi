param(
    [string]$SourcePath = "$PSScriptRoot\..\HSK-1 фразы.txt",
    [string]$SeedPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk_seed.json",
    [string]$OutputPath = "$PSScriptRoot\..\android\app\src\main\assets\hsk1_source_phrases.json"
)

$ErrorActionPreference = 'Stop'

# These source examples are either duplicated elsewhere in the file, use an
# unsuitable classifier, or are not natural enough to teach as a model sentence.
$excludedChinese = [System.Collections.Generic.HashSet[string]]::new([string[]]@(
    '那个杯子很贵。', '这个椅子很便宜。', '那个桌子很大。',
    '今年是一月一日。', '那个电脑一千元。', '我觉得这个电影很好看。',
    '我做事。', '钱少。', '我坐火车去上班。'
))

$sets = Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json
$hskOne = $sets | Where-Object { $_.name -eq 'HSK-1' }
$cardsByHanzi = @{}
foreach ($card in $hskOne.cards) {
    if (-not $cardsByHanzi.ContainsKey($card.hanzi)) { $cardsByHanzi[$card.hanzi] = $card }
}
$words = $cardsByHanzi.Keys | Sort-Object Length -Descending

function ChineseKey([string]$value) {
    return (($value.ToCharArray() | Where-Object { $_ -ge [char]0x3400 -and $_ -le [char]0x9fff }) -join '')
}

function Split-HskOneWords([string]$content) {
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

# This list mirrors the assets loaded by HanziDatabase. Compare Chinese text
# without punctuation so the imported material cannot duplicate an existing phrase.
$existing = [System.Collections.Generic.HashSet[string]]::new()
@('hsk1_phrases_seed.json', 'hsk1_context_pack_01.json', 'hsk_phrases_seed.json', 'hsk_context_exercises_seed.json', 'hsk3_context_pack_01.json') |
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
    $translation = $match.Groups[3].Value.Trim()
    $key = ChineseKey $content
    if ($excludedChinese.Contains($content) -or $existing.Contains($key)) { continue }
    $split = Split-HskOneWords $content
    if ($null -eq $split) { continue }

    $index = $phrases.Count + 1
    $phrases.Add([ordered]@{
        textKey = ('H1_SOURCE_{0:D3}' -f $index)
        number = 1
        content = $content
        pinyin = $pinyin
        translation = $translation
        construction = 'Дополнительная фраза HSK-1 из проверенного источника'
        cardKeys = @($split | ForEach-Object { [ordered]@{ hanzi = $_; pinyin = $cardsByHanzi[$_].pinyin } })
        exerciseTypes = @('SENTENCE_ORDER')
    })
    [void]$existing.Add($key)
}

$root = [ordered]@{
    format = 'hanzi-hsk1-source-phrases'
    version = 1
    source = 'HSK-1 фразы.txt'
    phrases = $phrases
}
[System.IO.File]::WriteAllText($OutputPath, ($root | ConvertTo-Json -Depth 8), [System.Text.UTF8Encoding]::new($false))
Write-Output "Generated $($phrases.Count) unique HSK-1 phrases in $OutputPath"
