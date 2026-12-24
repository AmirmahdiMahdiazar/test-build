package com.relaysms.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.role.DefaultSmsRoleHelper
import com.relaysms.app.ui.navigation.RelayNavHost
import com.relaysms.app.ui.theme.RelaySmsTheme

class MainActivity : ComponentActivity() {

    private val isDefaultSmsState = mutableStateOf(false)
    private val initialRecipientState = mutableStateOf<String?>(null)
    private val initialBodyState = mutableStateOf<String?>(null)

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions state is re-checked dynamically inside AdminSettingsScreen */ }

    private val roleRequestLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        isDefaultSmsState.value = DefaultSmsRoleHelper.isDefaultSmsApp(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        isDefaultSmsState.value = DefaultSmsRoleHelper.isDefaultSmsApp(this)
        requestRequiredPermissions()

        val app = application as RelaySmsApp
        setContent {
            RelaySmsTheme {
                RelayNavHost(
                    app = app,
                    isDefaultSms = isDefaultSmsState.value,
                    initialRecipient = initialRecipientState.value,
                    initialBody = initialBodyState.value,
                    onConsumeInitialIntent = {
                        initialRecipientState.value = null
                        initialBodyState.value = null
                    },
                    onRequestDefaultSmsRole = {
                        DefaultSmsRoleHelper.buildRequestRoleIntent(this)?.let { roleIntent ->
                            roleRequestLauncher.launch(roleIntent)
                        }
                    },
                    onRequestPermissions = { requestRequiredPermissions() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isDefaultSmsState.value = DefaultSmsRoleHelper.isDefaultSmsApp(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        if (action == Intent.ACTION_SENDTO || action == Intent.ACTION_SEND || action == Intent.ACTION_VIEW) {
            val recipient = intent.data?.schemeSpecificPart?.substringBefore("?")?.trim()
            val body = intent.getStringExtra(Intent.EXTRA_TEXT)
                ?: intent.getStringExtra("sms_body")
            if (!recipient.isNullOrBlank()) {
                initialRecipientState.value = recipient
            }
            if (!body.isNullOrBlank()) {
                initialBodyState.value = body
            }
        }
    }

    private fun requestRequiredPermissions() {
        val perms = buildList {
            add(Manifest.permission.READ_SMS)
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionsLauncher.launch(perms)
    }
}
