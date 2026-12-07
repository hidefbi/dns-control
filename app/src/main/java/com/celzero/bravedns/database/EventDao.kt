/*
 * Copyright 2025 RethinkDNS and its authors
 * Modifications Copyright 2026 hidefbi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.celzero.bravedns.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface EventDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: Event)

    @Query("DELETE FROM Events WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Query("SELECT * FROM Events ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getLatest(limit: Int): List<Event>

    @Query("SELECT * FROM Events WHERE eventType = :eventType ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getByType(eventType: EventType, limit: Int): List<Event>

    @Query("SELECT * FROM Events WHERE severity = :severity ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getBySeverity(severity: Severity, limit: Int): List<Event>

    @Query("SELECT * FROM Events WHERE source = :source ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getBySource(source: EventSource, limit: Int): List<Event>

    @Query("SELECT * FROM Events WHERE timestamp BETWEEN :startTime AND :endTime ORDER BY timestamp DESC")
    suspend fun getByTimeRange(startTime: Long, endTime: Long): List<Event>

    @Query("SELECT COUNT(*) FROM Events")
    suspend fun getCount(): Int

    // cannot be undone
    @Query("DELETE FROM Events")
    suspend fun deleteAll()

    @Query("SELECT * FROM Events ORDER BY timestamp DESC")
    fun getAllEventsPaged(): androidx.paging.PagingSource<Int, Event>

    @Query("SELECT * FROM Events WHERE LOWER(message) LIKE LOWER(:searchQuery) OR LOWER(details) LIKE LOWER(:searchQuery) OR LOWER(eventType) LIKE LOWER(:searchQuery) OR LOWER(source) LIKE LOWER(:searchQuery) ORDER BY timestamp DESC")
    fun getEventsBySearchPaged(searchQuery: String): androidx.paging.PagingSource<Int, Event>

    @Query("SELECT * FROM Events WHERE severity = :severity ORDER BY timestamp DESC")
    fun getEventsBySeverityPaged(severity: Severity): androidx.paging.PagingSource<Int, Event>

    @Query("SELECT * FROM Events WHERE severity = :severity AND (LOWER(message) LIKE LOWER(:searchQuery) OR LOWER(details) LIKE LOWER(:searchQuery) OR LOWER(eventType) LIKE LOWER(:searchQuery) OR LOWER(source) LIKE LOWER(:searchQuery)) ORDER BY timestamp DESC")
    fun getEventsBySeverityAndSearchPaged(severity: Severity, searchQuery: String): androidx.paging.PagingSource<Int, Event>

    @Query("SELECT * FROM Events WHERE source IN (:sources) ORDER BY timestamp DESC")
    fun getEventsBySourcesPaged(sources: List<EventSource>): androidx.paging.PagingSource<Int, Event>

    @Query("SELECT * FROM Events WHERE source IN (:sources) AND (LOWER(message) LIKE LOWER(:searchQuery) OR LOWER(details) LIKE LOWER(:searchQuery) OR LOWER(eventType) LIKE LOWER(:searchQuery) OR LOWER(source) LIKE LOWER(:searchQuery)) ORDER BY timestamp DESC")
    fun getEventsBySourcesAndSearchPaged(sources: List<EventSource>, searchQuery: String): androidx.paging.PagingSource<Int, Event>
}

