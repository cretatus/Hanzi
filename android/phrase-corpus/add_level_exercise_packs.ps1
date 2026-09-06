$path = "$PSScriptRoot\..\app\src\main\assets\hsk_context_exercises_seed.json"
$root = Get-Content -Raw $path | ConvertFrom-Json
$packs = @(
    @{ Level=2; Hanzi='爱好'; Pinyin='àihào'; Content='我的爱好是唱歌。'; ContentPinyin='Wǒ de àihào shì chànggē.'; Ru='Моё хобби — пение.'; En='My hobby is singing.'; Gap='我的____是唱歌。'; MatchStart='我的爱好是'; MatchEnd='唱歌。'; MiniQuestion='Какое у него хобби?'; MiniAnswer='Пение。'; Collocation='我的____是唱歌。'; Wrong=@('我的唱歌是爱好。','爱好我的唱歌是。','我的爱好唱歌是。') },
    @{ Level=3; Hanzi='安全'; Pinyin='ānquán'; Content='晚上一个人回家不安全。'; ContentPinyin='Wǎnshang yí ge rén huí jiā bù ānquán.'; Ru='Ночью небезопасно возвращаться домой одному.'; En='It is unsafe to go home alone at night.'; Gap='晚上一个人回家不____。'; MatchStart='晚上一个人回家'; MatchEnd='不安全。'; MiniQuestion='Почему ему не стоит идти домой одному ночью?'; MiniAnswer='Потому что это небезопасно。'; Collocation='注意____。'; Wrong=@('晚上一个人安全不回家。','晚上一个人回家安全不。','晚上不安全一个人回家。') },
    @{ Level=4; Hanzi='安排'; Pinyin='ānpái'; Content='老师安排我们明天考试。'; ContentPinyin='Lǎoshī ānpái wǒmen míngtiān kǎoshì.'; Ru='Учитель назначил нам экзамен на завтра.'; En='The teacher arranged an exam for us tomorrow.'; Gap='老师____我们明天考试。'; MatchStart='老师安排我们'; MatchEnd='明天考试。'; MiniQuestion='Что учитель назначил на завтра?'; MiniAnswer='Экзамен。'; Collocation='老师____了明天的考试。'; Wrong=@('老师我们安排明天考试。','老师安排明天我们考试。','安排老师我们明天考试。') },
    @{ Level=5; Hanzi='熬夜'; Pinyin='áoyè'; Content='明天要早起，今晚别熬夜。'; ContentPinyin='Míngtiān yào zǎoqǐ, jīnwǎn bié áoyè.'; Ru='Завтра нужно рано вставать, поэтому сегодня не засиживайся допоздна.'; En='You need to get up early tomorrow, so do not stay up late tonight.'; Gap='明天要早起，今晚别____。'; MatchStart='明天要早起，'; MatchEnd='今晚别熬夜。'; MiniQuestion='Почему сегодня не стоит засиживаться допоздна?'; MiniAnswer='Завтра нужно рано вставать。'; Collocation='别____。'; Wrong=@('明天要早起，熬夜别今晚。','明天早起要，今晚别熬夜。','今晚别熬夜，明天要早起别。') },
    @{ Level=6; Hanzi='昂贵'; Pinyin='ángguì'; Content='这台设备太昂贵了。'; ContentPinyin='Zhè tái shèbèi tài ángguì le.'; Ru='Это оборудование слишком дорогое.'; En='This equipment is too expensive.'; Gap='这台设备太____了。'; MatchStart='这台设备'; MatchEnd='太昂贵了。'; MiniQuestion='Почему покупка оборудования вызывает сомнения?'; MiniAnswer='Оно слишком дорогое。'; Collocation='价格很____。'; Wrong=@('这台设备昂贵太了。','太这台设备昂贵了。','这台设备太了昂贵。') }
)
foreach ($pack in $packs) {
    $target = $pack.Hanzi
    $phrase = [ordered]@{
        hskLevel=$pack.Level; textKey=("H{0}_EX_ALL" -f $pack.Level); number=1; content=$pack.Content; pinyin=$pack.ContentPinyin; translation=$pack.Ru; translationEn=$pack.En; construction='специально подготовленный набор контекстных упражнений';
        exerciseTypes=@('SENTENCE_GAP','SENTENCE_ORDER','SENTENCE_MATCH','MINI_TEXT','COLLOCATION','CONFUSABLE_WORDS','SENTENCE_ERROR')
        exerciseData=[ordered]@{
            SENTENCE_GAP=[ordered]@{question=$pack.Gap;correct=$target;options=@('书','茶','学校')}
            SENTENCE_ORDER=[ordered]@{question=$pack.Ru;correct=($pack.Content -replace '。','' -replace '，','');orderingTokens=(@(($pack.Content -replace '[。 ，]','').ToCharArray()) | ForEach-Object -Begin {$i=0} -Process {"$i|$_";$i++})}
            SENTENCE_MATCH=[ordered]@{question=($pack.MatchStart+' …');correct=$pack.MatchEnd;options=@('很好。','去学校。','喝茶。')}
            MINI_TEXT=[ordered]@{question=$pack.MiniQuestion;correct=$pack.MiniAnswer;options=@('因为天气很好。','因为他很忙。','因为朋友来了。')}
            COLLOCATION=[ordered]@{question=$pack.Collocation;correct=$target;options=@('书','茶','学校')}
            CONFUSABLE_WORDS=[ordered]@{question=$pack.Gap;correct=$target;options=@('书','茶','学校')}
            SENTENCE_ERROR=[ordered]@{question='Выберите грамматически правильное предложение。';correct=$pack.Content;options=$pack.Wrong}
        }
        cardKeys=@([ordered]@{hanzi=$target;pinyin=$pack.Pinyin})
    }
    $root.phrases += [pscustomobject]$phrase
}
[IO.File]::WriteAllText($path, ($root | ConvertTo-Json -Depth 12), [Text.UTF8Encoding]::new($false))
Write-Output 'Added HSK-2..6 exercise packs.'
