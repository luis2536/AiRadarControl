package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.CopilotExchange
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNominal

@Composable
fun CopilotRavScreen(
    history: List<CopilotExchange>,
    loading: Boolean,
    onAsk: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Default.MenuBook, contentDescription = null, tint = CyanTelemetry)
            Column {
                Text("Agente Copiloto RAG (RAV / OACI)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Búsqueda normativa local con citas verificables",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "Límites UAS RAV 107 cerca de SVMI",
                "MVA El Ávila escape STCA+",
                "Control CAMO horas TBO RAV 43",
                "Inspección grietas NDT RAV 145",
            ).forEachIndexed { index, prompt ->
                AssistChip(
                    onClick = { onAsk(prompt) },
                    label = { Text(prompt.take(22) + "…") },
                    modifier = Modifier.testTag("rag_chip_$index"),
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Consultar normativa RAV / AIP / OACI") },
            singleLine = true,
            trailingIcon = {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(
                        onClick = {
                            if (query.isNotBlank()) {
                                onAsk(query)
                                query = ""
                            }
                        },
                        modifier = Modifier.testTag("rag_send_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Consultar RAV")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("rag_query_input"),
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(history, key = { it.id }) { exchange ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                exchange.query,
                                style = MaterialTheme.typography.titleSmall,
                                color = CyanTelemetry,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                exchange.modeLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldNominal,
                            )
                        }
                        Text(exchange.answer, style = MaterialTheme.typography.bodyMedium)
                        exchange.citations.forEach { cit ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        "${cit.docId} • ${cit.section} (p.${cit.page}) • score ${cit.score}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CyanTelemetry,
                                    )
                                    Text(
                                        cit.snippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
