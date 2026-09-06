param(
    [string]$HskOnePath = "$PSScriptRoot\..\app\src\main\assets\hsk1_phrases_seed.json",
    [string]$HigherLevelsPath = "$PSScriptRoot\..\app\src\main\assets\hsk_phrases_seed.json"
)

$ErrorActionPreference = 'Stop'

function Write-JsonNoBom([string]$Path, [object]$Value) {
    $json = $Value | ConvertTo-Json -Depth 10
    [System.IO.File]::WriteAllText($Path, $json, [System.Text.UTF8Encoding]::new($false))
}

# These two phrases contain a linked word more than once, so a single global
# phrase-level "gap" permission would expose the answer elsewhere in the sentence.
$gapUnsafe = [System.Collections.Generic.HashSet[string]]::new([string[]]@(
    'H1_FAMILY_01:3',
    'H1_FOOD_01:1'
))

$hskOne = Get-Content -Raw -LiteralPath $HskOnePath | ConvertFrom-Json
foreach ($phrase in $hskOne.phrases) {
    $id = "$($phrase.textKey):$($phrase.number)"
    $types = if ($gapUnsafe.Contains($id)) {
        @('SENTENCE_ORDER')
    } else {
        @('SENTENCE_GAP', 'SENTENCE_ORDER')
    }
    $phrase | Add-Member -NotePropertyName exerciseTypes -NotePropertyValue $types -Force
}
Write-JsonNoBom $HskOnePath $hskOne

$higher = Get-Content -Raw -LiteralPath $HigherLevelsPath | ConvertFrom-Json
foreach ($phrase in $higher.phrases) {
    # The generated prompts are safe only for reconstruction; they do not
    # contain semantic context, a collocation, a contrast set, or a designed error.
    $phrase | Add-Member -NotePropertyName exerciseTypes -NotePropertyValue @('SENTENCE_ORDER') -Force
}
Write-JsonNoBom $HigherLevelsPath $higher
Write-Output 'Annotated HSK phrase exercise types.'
