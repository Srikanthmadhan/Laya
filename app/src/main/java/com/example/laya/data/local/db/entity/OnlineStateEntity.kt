package com.example.laya.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "online_state")
data class OnlineStateEntity(@PrimaryKey val name: String, val payload: String)
