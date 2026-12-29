package ru.kuzmin.hanzi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kuzmin.hanzi.ui.tr

internal data class ProgressPanel(val text: String, val title: String, val details: String,
    val enabled: Boolean = true, val tag: String = "", val mastery: MasteryDetailsRequest? = null,
    val learned: Boolean = false, val error: Boolean = false, val debt: Boolean = false)
internal data class ExercisePanels(val status: ProgressPanel, val series: ProgressPanel)
internal val EmptyStatusPanel=ProgressPanel("","Статус упражнения","",false)
internal val LoadingProgressPanel=ProgressPanel("…","Прогресс","",false)

@Composable
internal fun ExerciseBackButton(onBack: () -> Unit,modifier: Modifier=Modifier,compact: Boolean=false) {
    OutlinedButton(onClick=onBack,modifier=modifier.height(36.dp),shape=RoundedCornerShape(8.dp),
        border=BorderStroke(1.dp,Color.Black),contentPadding=PaddingValues(horizontal=if(compact) 4.dp else 10.dp,vertical=0.dp)) {
        Text(tr("← Назад","← Back"),fontSize=if(compact) 12.sp else 14.sp,maxLines=1)
    }
}

@Composable
internal fun ExerciseHeader(onBack: () -> Unit,panels: ExercisePanels,modifier: Modifier=Modifier,
    backTag: String="training.back",controls: @Composable RowScope.() -> Unit = {}) {
    var dialog by remember { mutableStateOf<Int?>(null) }
    Row(modifier.fillMaxWidth().height(40.dp).testTag("exercise.header"),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        ExerciseBackButton(onBack,Modifier.width(64.dp).testTag(backTag),compact=true)
        ProgressPanelButton(panels.status,Modifier.width(44.dp).testTag("exercise.status")) { dialog=0 }
        ProgressPanelButton(panels.series,Modifier.weight(1f).testTag("exercise.series")) { dialog=1 }
        // Reserve four controls even before AI is shown, so neither panel changes width after an answer.
        Row(Modifier.width(148.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End),content=controls)
    }
    dialog?.let { which ->
        val panel=if(which==0) panels.status else panels.series
        AlertDialog(onDismissRequest={ dialog=null },title={ Text(panel.title) },
            text={
                val request = panel.mastery
                if (request == null) Text(panel.details, modifier = Modifier.verticalScroll(rememberScrollState()).testTag("exercise.progress.details"))
                else Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(panel.details, modifier = Modifier.testTag("exercise.progress.details"))
                    CardMasteryDetailsPanel(request)
                }
            },
            confirmButton={ TextButton(onClick={ dialog=null }) { Text(tr("Закрыть","Close")) } })
    }
}

@Composable
private fun ProgressPanelButton(panel: ProgressPanel,modifier: Modifier,onClick: () -> Unit) {
    val measurer=rememberTextMeasurer()
    val shape=RoundedCornerShape(8.dp)
    val style=MaterialTheme.typography.labelLarge.copy(color=Color.Black,textAlign=TextAlign.Center)
    BoxWithConstraints(modifier.height(36.dp).clip(shape)
        .background(when { panel.error -> Color(0xFFFFC5CD); panel.learned -> Color(0xFFBDEBD4)
            panel.debt -> Color(0xFFFFE799); else -> Color.Transparent }).border(1.dp,Color.Black,shape)
        .clickable(enabled=panel.enabled,role=Role.Button,onClick=onClick).padding(horizontal=1.dp,vertical=1.dp),
        contentAlignment=Alignment.Center) {
        val density=androidx.compose.ui.platform.LocalDensity.current
        val constraints=with(density) { Constraints(maxWidth=maxWidth.roundToPx(),maxHeight=maxHeight.roundToPx()) }
        val layout=remember(panel.text,constraints,style,density.density,density.fontScale) {
            fun fits(text: String,size: Int,lines: Int)=!measurer.measure(text,
                style.copy(fontSize=size.sp,lineHeight=(size+1).sp),constraints=constraints,
                maxLines=lines,softWrap=lines>1).hasVisualOverflow
            val singleSize=(14 downTo 10).firstOrNull { fits(panel.text,it,1) }
            if(singleSize!=null) Triple(panel.text,singleSize,1) else {
                val wrapped=panel.text.replace("/","/\n").replace("+","+\n")
                Triple(wrapped,(14 downTo 10).firstOrNull { fits(wrapped,it,2) } ?: 10,2)
            }
        }
        BasicText(layout.first,style=style.copy(fontSize=layout.second.sp,lineHeight=(layout.second+1).sp),
            maxLines=layout.third,softWrap=layout.third>1,
            modifier=(if(panel.tag.isEmpty()) Modifier else Modifier.testTag(panel.tag)).fillMaxWidth()
                .semantics { text=AnnotatedString(panel.text) })
    }
}
