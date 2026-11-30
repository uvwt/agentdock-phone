package com.uvwt.agentdock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.uvwt.agentdock.R

@Composable
internal fun AgentDockLogo(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(R.drawable.agentdock_logo),
        contentDescription = "AgentDock",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}
