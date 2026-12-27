package com.labmate.app.data

import java.util.UUID

import com.google.gson.annotations.SerializedName

enum class SubstanceType(val displayName: String) { 
    @SerializedName("LIQUID", alternate = ["Kimyasal", "Sıvı", "liquid", "chemical"]) LIQUID("Sıvı"), 
    @SerializedName("SOLID", alternate = ["Katı", "solid"]) SOLID("Katı"), 
    @SerializedName("BIOLOGICAL", alternate = ["Biyolojik", "biological"]) BIOLOGICAL("Biyolojik") 
}

data class Substance(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: SubstanceType,
    val addedBy: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class WellState(
    val row: Int, // Örn: 0..7 (A..H)
    val col: Int, // Örn: 0..11 (1..12)
    val substances: List<Substance> = emptyList()
)

data class BiologicalSample(
    val id: String,
    val name: String,
    val isConnectedToExperiment: Boolean
)
