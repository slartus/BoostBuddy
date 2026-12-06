package ru.slartus.boostbuddy.data.repositories

import kotlinx.serialization.json.Json
import ru.slartus.boostbuddy.data.api.model.RemotePostResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PostAccessMappingTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun keepsSubscriptionRequirementAndPinFromApi() {
        val response = json.decodeFromString<RemotePostResponse.Post>(
            """
            {
                "id": "telegram-chat",
                "int_id": 1,
                "createdAt": 1746733045,
                "user": {"name": "Тени Города"},
                "hasAccess": false,
                "isPinned": true,
                "subscriptionLevel": {"id": 3223255, "name": "Я ЗНАЮ БОЛЬШЕ ЧЕМ ДРУГИЕ"}
            }
            """.trimIndent()
        )

        val post = assertNotNull(response.mapToPostOrNull())
        assertFalse(post.hasAccess)
        assertTrue(post.isPinned)
        assertEquals("Я ЗНАЮ БОЛЬШЕ ЧЕМ ДРУГИЕ", post.subscriptionLevelName)
    }

    @Test
    fun handlesMissingAccessMetadata() {
        val response = json.decodeFromString<RemotePostResponse.Post>(
            """{"id":"open-post","int_id":1,"createdAt":1746733045,"user":{"name":"Автор"}}"""
        )

        val post = assertNotNull(response.mapToPostOrNull())
        assertTrue(post.hasAccess)
        assertFalse(post.isPinned)
        assertNull(post.subscriptionLevelName)
    }
}
