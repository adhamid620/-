package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "video_projects")
data class VideoProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val prompt: String,
    val mediaStoreUri: String,
    val displayFileName: String,
    val thumbnailPath: String,
    val durationSeconds: Int,
    val width: Int,
    val height: Int,
    val fileSizeBytes: Long,
    val publishDescription: String,
    val hashtagsJoined: String,
    val chaptersJson: String,
    val createdAtMillis: Long
)
