package com.spiritfenix.veil.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.spiritfenix.veil.ui.generated.resources.Res
import com.spiritfenix.veil.ui.generated.resources.connecting
import org.jetbrains.compose.resources.stringResource

@Composable
fun ConnectingBanner() {
	Surface(Modifier.fillMaxWidth().testTag("offline")) {
		Row(
			Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp),
		) {
			CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp)
			Text(
				stringResource(Res.string.connecting),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
			)
		}
	}
}