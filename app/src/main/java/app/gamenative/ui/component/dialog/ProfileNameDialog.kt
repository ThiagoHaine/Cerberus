package app.gamenative.ui.component.dialog

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.gamenative.R
import app.gamenative.ui.component.NoExtractOutlinedTextField
import app.gamenative.ui.component.RingTextButton
import app.gamenative.ui.theme.PluviaTheme
import app.gamenative.ui.theme.ThemedAlertDialog

@Composable
internal fun ProfileNameDialog(
    title: String,
    initialName: String,
    labelResId: Int = R.string.nexus_profile_name,
    maxLength: Int = Int.MAX_VALUE,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }

    ThemedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            NoExtractOutlinedTextField(
                value = name,
                onValueChange = { name = it.take(maxLength) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(labelResId)) },
                singleLine = true,
            )
        },
        confirmButton = {
            RingTextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotBlank(),
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            RingTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
        containerColor = PluviaTheme.dialogContainerColor,
        titleContentColor = PluviaTheme.dialogTitleColor,
        textContentColor = PluviaTheme.dialogTextColor,
    )
}
