# Repeatable on-device regression. Only the isolated ru.kuzmin.hanzi.uitest
# build is installed; never switch this script to the debug build type.
[CmdletBinding()]
param([switch]$List)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$prefix = 'ru.kuzmin.hanzi.'
$scenarios = @(
    'HanziUiScenarioTest#homeScreenShowsDictionariesAndLanguageMenu'
    'HanziUiScenarioTest#learningModeCanBeOpenedAndCancelled'
    'HanziUiScenarioTest#customDictionaryCanAddCardOpenImportsAndBeDeleted'
    'HomeScrollInstrumentedTest#onlyDictionaryListScrollsAndPositionSurvivesNavigationAndRecreation'
    'HomeDictionaryOrderUiInstrumentedTest#reorderAndEnableOnHomePersistWhileGeneralStaysLast'
    'CardListFilterUiInstrumentedTest#substringEnteredInFilterIsReturnedWithTheFilter'
    'PhraseImportUiInstrumentedTest#userCanCopyPromptPastePreparedPhrasesAndImport'
    'ReviewSettingsUiInstrumentedTest#reviewStartsAtThreeAndSliderFollowsTheWordThreshold'
    'StudyShareUiInstrumentedTest#applySavesShareReturnsHomeAndReopeningShowsSavedValue'
    'ExerciseHeaderUiInstrumentedTest#dailySeriesUpdatesImmediatelyAfterCorrectAnswerBeforeNext'
    'ExerciseHeaderUiInstrumentedTest#cardStatusShowsExerciseResultsStrokesAndExpandableLinkedPhrases'
    'ExerciseHeaderUiInstrumentedTest#compactHeaderFitsWithFourControlsAndLivePanelDetails'
    'SentenceSlotsUiInstrumentedTest#slotsToggleReleaseTokensAndUndoLastInsertionWithoutChangingEarlierPositions'
    'SentenceSlotsUiInstrumentedTest#writingAudioCanReplayAndRepeatedCharacterStartsWithAnEmptyCanvas'
    'SequentialPhraseUiInstrumentedTest#wrongChoiceCanBeRetriedAndTranslationsAppearAfterSuccess'
    'SentenceTranslationUiInstrumentedTest#translationCreditsAllWordsAndWrongAnswerMatchesThenResumesTheSamePhrase'
    'PhraseTrainingUiInstrumentedTest#allAndNewModesUseDifferentQueuesWithoutResettingProgress'
    'WordMatchingUiInstrumentedTest#balanceUpdatesForEachPairWithoutRevealingTheRightAnswer'
    'WordMatchingUiInstrumentedTest#pinyinPairsRevealOneMeaningAndAiContainsAnswersWithoutWordOnlyActions'
    'WordMatchingUiInstrumentedTest#mainTrainingRestoresCompletedPairWithoutSecondCreditAndAdvances'
    'VoluntaryReviewUiInstrumentedTest#rankedReviewRestartsTimersRepairsErrorsAndPreservesTheMainSession'
    'TrainingEditorUiInstrumentedTest#gearEditsSystemWordAndPhraseWithoutChangingProgress'
    'DeferredDrillUiInstrumentedTest#newLaunchAndLeavingTrainingDiscardPlansWithoutResettingProgress'
    'DeferredDrillUiInstrumentedTest#matchingErrorQueuesBothCardsForOrdinaryTrainingWithoutExtraSeries'
    'DeferredDrillUiInstrumentedTest#drawingHintImmediatelyQueuesTheExercise'
    'ConsolidationUiInstrumentedTest#masteryDetailsExplainRotationAndRemainVisibleAfterReopening'
    'HanziFontUiInstrumentedTest#wordStylesMatchingComparisonAndSettingsKeepTheirScopeAndStayStable'
    'SystemCardCorrectionUiInstrumentedTest#onlyLongPressInEitherDictionaryOpensSharedEditor'
    'PhraseWordColorsUiInstrumentedTest#listAndDetailsShowThreeColorsAndRefreshAfterWordIntroduction'
    'WordChoiceFeedbackUiInstrumentedTest#revealsChoiceSourcesPenalizesOnlySelectedDistractorAndSpeaksRightPinyin'
    'SentenceOrderTemplateUiInstrumentedTest#templateGrowsCreditsOnlyHiddenWordsAndNewPhrasesRequireFullAssembly'
    'ExerciseInputRegressionUiTest#keyboardHanziAcceptsAnAnswerAndShowsFeedback'
    'ExerciseInputRegressionUiTest#keyboardPinyinAcceptsMarkedTones'
    'ExerciseInputRegressionUiTest#multiSyllableToneGridChecksSelectedTones'
    'ExerciseInputRegressionUiTest#keyboardPhraseFillsTwoGaps'
    'ExerciseInputRegressionUiTest#wordAssemblyUsesTenDistractorsAndSupportsUndo'
    'FirstReviewExerciseUiInstrumentedTest#expiredReviewSurvivesMatchingRestartAndBackupWithAvailableExercise'
    'StudyProgramsInstrumentedTest#mixedRepairsRestartFreshKeepTimersOwnershipAndOrdinarySession'
    'AiPromptAndroidInstrumentedTest#defaultAndCustomPromptsRenderOnAndroid'
    'DashboardStatisticsInstrumentedTest#dashboardUsesTransitionsAndRetainsFullAssemblyTimeAfterBackup'
)
if ($List) { $scenarios; return }
$selection = ($scenarios | ForEach-Object { $prefix + $_ }) -join ','
Write-Host "Running $($scenarios.Count) functional scenarios on connected Android devices (isolated uiTest app)."
Push-Location (Join-Path $root 'android')
try {
    & .\gradlew.bat '-PhanziTestBuildType=uiTest' ':app:connectedUiTestAndroidTest' "-Pandroid.testInstrumentationRunnerArguments.class=$selection" '--console=plain'
    $result = $LASTEXITCODE
    Write-Host 'Report: android/app/build/reports/androidTests/connected/uiTest/index.html'
    if ($result -ne 0) { exit $result }
} finally {
    Pop-Location
}
