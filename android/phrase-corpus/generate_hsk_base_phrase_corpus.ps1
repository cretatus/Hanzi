param(
    [string]$SeedPath = "$PSScriptRoot\..\app\src\main\assets\hsk_seed.json",
    [string]$OutputPath = "$PSScriptRoot\..\app\src\main\assets\hsk_phrases_seed.json"
)

$ErrorActionPreference = 'Stop'
$sets = Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json
$templates = @(
    @{ Chinese = '请读：{0}。'; Pinyin = 'Qǐng dú: {0}.'; Russian = 'Прочитайте слово: «{0}».'; English = 'Read the word: “{0}”.'; Construction = '请 + 读 + целевое слово' },
    @{ Chinese = '请写：{0}。'; Pinyin = 'Qǐng xiě: {0}.'; Russian = 'Напишите слово: «{0}».'; English = 'Write the word: “{0}”.'; Construction = '请 + 写 + целевое слово' },
    @{ Chinese = '请听：{0}。'; Pinyin = 'Qǐng tīng: {0}.'; Russian = 'Послушайте слово: «{0}».'; English = 'Listen to the word: “{0}”.'; Construction = '请 + 听 + целевое слово' }
)

$phrases = [System.Collections.Generic.List[object]]::new()
foreach ($set in $sets) {
    $level = [int]($set.name -replace '^HSK-', '')
    if ($level -lt 2) { continue }
    $index = 0
    foreach ($card in $set.cards) {
        $index++
        $template = $templates[($index - 1) % $templates.Count]
        # Digits in a few source entries distinguish homographs in the source only; the natural key has no suffix.
        $hanzi = ([string]$card.hanzi) -replace '\d+$', ''
        $pinyin = [string]$card.pinyin
        $phrases.Add([ordered]@{
            hskLevel = $level
            textKey = ('H{0}_BASE_{1:D4}' -f $level, $index)
            number = 1
            content = ($template.Chinese -f $hanzi)
            pinyin = ($template.Pinyin -f $pinyin)
            translation = ($template.Russian -f $hanzi)
            translationEn = ($template.English -f $hanzi)
            construction = $template.Construction
            cardKeys = @([ordered]@{ hanzi = $hanzi; pinyin = $pinyin })
        })
    }
}

$root = [ordered]@{
    format = 'hanzi-hsk-phrase-corpus'
    version = 1
    generated = 'base-coverage'
    phrases = $phrases
}
$json = $root | ConvertTo-Json -Depth 8
[System.IO.File]::WriteAllText($OutputPath, $json, [System.Text.UTF8Encoding]::new($false))
Write-Output ("Generated {0} phrases in {1}" -f $phrases.Count, $OutputPath)
