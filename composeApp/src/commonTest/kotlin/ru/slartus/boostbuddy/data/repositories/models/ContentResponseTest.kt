package ru.slartus.boostbuddy.data.repositories.models

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentResponseTest {
    @Test
    fun audioWithUrlAndNoDurationIsPlayable() {
        val content = Json.decodeFromString<ContentResponse>(
            """{"type":"audio_file","url":"https://example.com/audio.mp3"}"""
        )

        assertEquals(Content.AudioFile("", "https://example.com/audio.mp3"), content.mapToContent())
    }

    @Test
    fun invalidKnownBlockKeepsItsType() {
        for (url in listOf(null, " ")) {
            assertEquals(
                Content.Unknown("audio_file"),
                ContentResponse(type = "audio_file", url = url).mapToContent()
            )
        }
    }

    @Test
    fun unrecognisedBlockKeepsItsType() {
        assertEquals(Content.Unknown("embed"), ContentResponse(type = "embed").mapToContent())
    }

    @Test
    fun unknownBlockRoundTripsThroughContentSerializer() {
        val content = Content.Unknown("embed")
        val encoded = Json.encodeToString(Content.serializer(), content)

        assertEquals(content, Json.decodeFromString(Content.serializer(), encoded))
    }
}
