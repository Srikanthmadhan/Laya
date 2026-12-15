package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "missing_artwork")
data class MissingArtworkEntity(
    @PrimaryKey val trackKey: String
)
