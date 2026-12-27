package com.labmate.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "experiments")
data class ExperimentEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val researcher: String,
    val organism: String,
    val date: Long,
    val plateFormat: Int,
    val wellDataJson: String,
    val tubeCountVal: Int,
    val tubeDataJson: String,
    val currentStep: Int,
    val notes: String
)
