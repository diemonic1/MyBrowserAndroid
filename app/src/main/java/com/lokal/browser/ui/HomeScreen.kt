package com.lokal.browser.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.lokal.browser.R

/** The main screen, also "a new tab". For now the background and the panel; the site buttons are stage 3. */
@Composable
fun HomeScreen() {
    Box(Modifier.fillMaxSize().blockTouches()) {
        Image(painterResource(R.drawable.default_background), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        BottomPanel(
            address = null, leftIcon = Lucide.Plus, leftLabel = "Поиск по фото", onLeft = ::notReady, onField = { Ui.editing = "" },
            modifier = Modifier.align(Alignment.BottomCenter).background(Color(0xCC24291F)),
        )
    }
}
