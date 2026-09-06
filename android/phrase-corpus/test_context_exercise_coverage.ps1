param(
    [string]$SeedPath = "$PSScriptRoot\..\app\src\main\assets\hsk_seed.json",
    [string[]]$PhrasePaths = @(
        "$PSScriptRoot\..\app\src\main\assets\hsk1_phrases_seed.json",
        "$PSScriptRoot\..\app\src\main\assets\hsk1_context_pack_01.json",
        "$PSScriptRoot\..\app\src\main\assets\hsk_phrases_seed.json",
        "$PSScriptRoot\..\app\src\main\assets\hsk_context_exercises_seed.json",
        "$PSScriptRoot\..\app\src\main\assets\hsk3_context_pack_01.json"
    ),
    [string]$OutputPath = "$PSScriptRoot\context_exercise_coverage_report.json",
    [switch]$RequireComplete
)

# Checks the corpus with the same normalized {hanzi, pinyin} link semantics as
# HanziDatabase.seedHskPhrases. A phrase may deliberately cover several cards.
$ErrorActionPreference = 'Stop'
$exerciseTypes = @('SENTENCE_GAP', 'SENTENCE_ORDER', 'SENTENCE_MATCH', 'MINI_TEXT', 'COLLOCATION', 'CONFUSABLE_WORDS', 'SENTENCE_ERROR')
$preparedTypes = @('SENTENCE_MATCH', 'MINI_TEXT', 'COLLOCATION', 'CONFUSABLE_WORDS', 'SENTENCE_ERROR')

function Normalize-Hanzi([string]$Value) { return (($Value ?? '').Trim() -replace '\d+$', '') }
function Normalize-Pinyin([string]$Value) { return ((($Value ?? '').Normalize([Text.NormalizationForm]::FormC).ToLowerInvariant()) -replace '\s+', '') }
function Get-CardKey([string]$Hanzi, [string]$Pinyin) { return "$(Normalize-Hanzi $Hanzi)`0$(Normalize-Pinyin $Pinyin)" }
function Get-Value($Object, [string]$Name) { $p = $Object.PSObject.Properties[$Name]; if ($null -eq $p) { return $null }; return $p.Value }
function Write-JsonNoBom([string]$Path, [object]$Value) { [IO.File]::WriteAllText($Path, ($Value | ConvertTo-Json -Depth 12), [Text.UTF8Encoding]::new($false)) }

$allCards = [Collections.Generic.List[object]]::new()
foreach ($set in (Get-Content -Raw -LiteralPath $SeedPath | ConvertFrom-Json)) {
    $level = [int]($set.name -replace '^HSK-', '')
    foreach ($card in $set.cards) {
        $allCards.Add([ordered]@{ id = "$level|$(Get-CardKey $card.hanzi $card.pinyin)"; level = $level; hanzi = Normalize-Hanzi $card.hanzi; pinyin = $card.pinyin; key = Get-CardKey $card.hanzi $card.pinyin })
    }
}
$coverage = @{}
foreach ($card in $allCards) { $coverage[$card.id] = @{} }
$cardsByKey = @{}
foreach ($card in $allCards) {
    if (-not $cardsByKey.ContainsKey($card.key)) { $cardsByKey[$card.key] = [Collections.Generic.List[object]]::new() }
    $cardsByKey[$card.key].Add($card)
}
$errors = [Collections.Generic.List[string]]::new()
$phraseCount = 0

foreach ($path in $PhrasePaths) {
    $root = Get-Content -Raw -LiteralPath $path | ConvertFrom-Json
    $defaultLevel = if ((Split-Path -Leaf $path) -eq 'hsk1_phrases_seed.json') { 1 } else { 0 }
    foreach ($phrase in @($root.phrases)) {
        $phraseCount++
        $label = "$(Split-Path -Leaf $path):$($phrase.textKey):$($phrase.number)"
        $level = Get-Value $phrase 'hskLevel'; if ($null -eq $level) { $level = $defaultLevel }
        if ([int]$level -notin 1..6) { $errors.Add("${label}: недопустимый hskLevel '$level'"); continue }
        $content = [string](Get-Value $phrase 'content')
        if ([string]::IsNullOrWhiteSpace($content)) { $errors.Add("${label}: пустой content") }
        $declared = @((Get-Value $phrase 'exerciseTypes'))
        if ($declared.Count -ne @($declared | Select-Object -Unique).Count) { $errors.Add("${label}: повтор типа упражнения") }
        foreach ($type in $declared) { if ($type -notin $exerciseTypes) { $errors.Add("${label}: неизвестный тип '$type'") } }

        $dataByType = Get-Value $phrase 'exerciseData'
        $hasCardSpecificData = $null -ne (Get-Value $phrase 'cardExerciseData')
        foreach ($type in $declared | Where-Object { $_ -in $exerciseTypes }) {
            $data = if ($null -eq $dataByType) { $null } else { Get-Value $dataByType $type }
            if ($type -in $preparedTypes -and $null -eq $data -and -not $hasCardSpecificData) { $errors.Add("${label}: $type требует exerciseData"); continue }
            if ($null -eq $data) { continue }
            foreach ($field in @('question', 'correct')) { if ([string]::IsNullOrWhiteSpace([string](Get-Value $data $field))) { $errors.Add("${label}: $type имеет пустое $field") } }
            $rawOptions = Get-Value $data 'options'
            $options = if ($null -eq $rawOptions) { @() } else { @($rawOptions) }
            if ($type -ne 'SENTENCE_ORDER' -and $options.Count -lt 3) { $errors.Add("${label}: $type требует не менее трёх отвлекающих вариантов") }
            if ($options.Count -gt 0 -and @($options | Select-Object -Unique).Count -ne $options.Count) { $errors.Add("${label}: $type содержит дубли вариантов") }
            if ($type -eq 'SENTENCE_ORDER') {
                $tokens = @((Get-Value $data 'orderingTokens'))
                if ($tokens.Count -lt 2 -or @($tokens | Where-Object { $_ -notmatch '^\d+\|.+' }).Count) { $errors.Add("${label}: некорректные orderingTokens") }
            }
        }

        foreach ($reference in @($phrase.cardKeys)) {
            $key = Get-CardKey $reference.hanzi $reference.pinyin
            $linked = if ($cardsByKey.ContainsKey($key)) {
                @($cardsByKey[$key] | Where-Object { $_.level -le [int]$level })
            } else {
                @()
            }
            if ($linked.Count -eq 0) { $errors.Add("${label}: неизвестная или более поздняя карточка '$($reference.hanzi) + $($reference.pinyin)'"); continue }
            if ($content -notlike "*$(Normalize-Hanzi $reference.hanzi)*") { $errors.Add("${label}: content не содержит связанное слово '$($reference.hanzi)'"); continue }
            $cardDataByKey = Get-Value $phrase 'cardExerciseData'
            $specificData = if ($null -eq $cardDataByKey) { $null } else { Get-Value $cardDataByKey $key }
            $typesForCard = if ($null -eq $specificData) {
                @($declared | Where-Object { $_ -in $exerciseTypes })
            } else {
                @($specificData.PSObject.Properties.Name | Where-Object { $_ -in $exerciseTypes })
            }
            foreach ($card in $linked) { foreach ($type in $typesForCard) { $coverage[$card.id][$type] = $true } }
        }
    }
}

$byLevel = [Collections.Generic.List[object]]::new()
$missingCards = [Collections.Generic.List[object]]::new()
foreach ($level in 1..6) {
    $cards = @($allCards | Where-Object { $_.level -eq $level } | Sort-Object hanzi, pinyin)
    $typeCounts = [ordered]@{}
    foreach ($type in $exerciseTypes) { $typeCounts[$type] = @($cards | Where-Object { $coverage[$_.id].ContainsKey($type) }).Count }
    $complete = 0
    foreach ($card in $cards) {
        $missing = @($exerciseTypes | Where-Object { -not $coverage[$card.id].ContainsKey($_) })
        if ($missing.Count) { $missingCards.Add([ordered]@{ level = $level; hanzi = $card.hanzi; pinyin = $card.pinyin; missingTypes = $missing }) } else { $complete++ }
    }
    $byLevel.Add([ordered]@{ level = "HSK-$level"; cards = $cards.Count; completeCards = $complete; coverageByType = $typeCounts })
}

$report = [ordered]@{
    generatedAt = (Get-Date).ToUniversalTime().ToString('o'); phraseFiles = @($PhrasePaths | ForEach-Object { Split-Path -Leaf $_ }); phraseCount = $phraseCount
    requiredTypes = $exerciseTypes; cards = $allCards.Count; completeCards = ($allCards.Count - $missingCards.Count)
    byLevel = $byLevel; structuralErrors = $errors; missingCards = $missingCards
}
Write-JsonNoBom $OutputPath $report
Write-Output "Проверено карточек: $($report.cards); полностью покрыто: $($report.completeCards); структурных ошибок: $($errors.Count)."
Write-Output "Отчёт: $OutputPath"
if ($RequireComplete -and ($errors.Count -gt 0 -or $report.completeCards -ne $report.cards)) { exit 1 }
