package com.relaysms.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.role.DefaultSmsRoleHelper
import com.relaysms.app.ui.navigation.RelayNavHost
import com.relaysms.app.ui.theme.RelaySmsTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val isDefaultSmsState = mutableStateOf(false)
    private val initialRecipientState = mutableStateOf<String?>(null)
    private val initialBodyState = mutableStateOf<String?>(null)

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.READ_SMS] == true) {
            triggerHistoricalSync()
        }
    }

    private val roleRequestLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val nowDefault = DefaultSmsRoleHelper.isDefaultSmsApp(this)
        isDefaultSmsState.value = nowDefault
        if (nowDefault) {
            triggerHistoricalSync()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        isDefaultSmsState.value = DefaultSmsRoleHelper.isDefaultSmsApp(this)
        requestRequiredPermissions()
        if (hasReadSmsPermission()) {
            triggerHistoricalSync()
        }

        val app = application as RelaySmsApp
        setContent {
            RelaySmsTheme {
                var started by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { started = true }
                val alpha by animateFloatAsState(
                    targetValue = if (started) 1f else 0f,
                    animationSpec = tween(320),
                    label = "startupFade"
                )
                Box(modifier = Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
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
                            DefaultSmsRoleHelper.buildRequestRoleIntent(this@MainActivity)?.let { roleIntent ->
                                roleRequestLauncher.launch(roleIntent)
                            }
                        },
                        onRequestPermissions = { requestRequiredPermissions() }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val nowDefault = DefaultSmsRoleHelper.isDefaultSmsApp(this)
        if (nowDefault && !isDefaultSmsState.value) {
            triggerHistoricalSync()
        }
        isDefaultSmsState.value = nowDefault
    }

    private fun hasReadSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun triggerHistoricalSync() {
        val app = application as RelaySmsApp
        lifecycleScope.launch {
            app.smsRepository.syncExistingSmsFromSystem()
        }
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
