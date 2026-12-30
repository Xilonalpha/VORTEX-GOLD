package com.chemscanner.omniscient.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class LicenseActivity : ComponentActivity() {

    @Inject lateinit var globalKnowledge: GlobalKnowledgeRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Color.Black,
                surface = Color.Black,
                onSurface = Color.White
            )) {
                Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
                    LicenseScreen(globalKnowledge) {
                        val intent = Intent(this, SovereignMeshActivity::class.java)
                        startActivity(intent)
                        finish()
                    }
                }
            }
        }
    }
}

@Composable
fun LicenseScreen(
    globalKnowledge: GlobalKnowledgeRepository,
    onActivated: () -> Unit
) {
    val context = LocalContext.current
    var licenseCode by remember { mutableStateOf("") }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "SYSTEM LOCK: XILON CORE",
            color = Color.Red,
            fontSize = 20.sp,
            fontWeight = FontWeight.Black
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Aplicația necesită o licență validă pentru a activa modulele de criptare.",
            color = Color.Gray,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        
        Spacer(Modifier.height(32.dp))
        
        SovereignTerminalInput(
            value = licenseCode,
            onValueChange = { licenseCode = it },
            placeholder = "ENTER LICENSE CODE...",
            accentColor = Color.Cyan,
            icon = Icons.Default.Key
        )
        
        Spacer(Modifier.height(24.dp))
        
        Button(
            onClick = {
                if (globalKnowledge.verifyLicense(licenseCode)) {
                    Toast.makeText(context, "CORE ACTIVATED", Toast.LENGTH_SHORT).show()
                    onActivated()
                } else {
                    Toast.makeText(context, "INVALID CODE", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Color.Cyan),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
        ) {
            Text("ACTIVATE CORE", color = Color.Black, fontWeight = FontWeight.Bold)
        }
        
        Spacer(Modifier.height(16.dp))
        
        OutlinedButton(
            onClick = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/cozkai"))
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth(),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color.Yellow),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
        ) {
            Icon(Icons.Default.ShoppingCart, null, tint = Color.Yellow)
            Spacer(Modifier.width(8.dp))
            Text("PURCHASE LICENSE", color = Color.Yellow)
        }
    }
}
