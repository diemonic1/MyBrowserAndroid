package com.lokal.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Extensions come at stage 11. */
@Composable
fun ExtensionsScreen() {
    Column(Modifier.fillMaxSize().background(Lk.bg).blockTouches().systemBarsPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Lucide.ArrowLeft, Ui::back, Modifier.label("Назад"))
            Text("Расширения", style = Lk.sansStyle(18.sp, FontWeight.SemiBold, Lk.white))
        }
        EmptyList("Расширений пока нет", "Они появятся в одной из следующих сборок.")
    }
}
