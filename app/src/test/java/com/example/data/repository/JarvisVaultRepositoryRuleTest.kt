package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.UUID

class JarvisVaultRepositoryRuleTest : FirestoreEmulatorTestBase() {

    @Test
    fun saveAndObserveVaultNote_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = JarvisVaultRepository(firestore)
        val uniqueFile = "offers_${UUID.randomUUID().toString().take(8)}.md"

        val noteId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.saveVaultNote(
                fileName = uniqueFile,
                title = "Offers & Pricing",
                category = "memory",
                content = "# Core Offer: $2,500 Sprint"
            ).getOrThrow()
        }
        assertTrue(noteId.isNotBlank())

        val notes = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeVaultNotes(uid).first { list -> list.any { it.id == noteId } }
        }
        assertTrue(notes.any { it.fileName == uniqueFile })
    }

    @Test
    fun saveAndRunSkill_authenticatedOwner_succeeds() = runBlocking {
        val uid = signInTestUser(ALICE_EMAIL)
        val repository = JarvisVaultRepository(firestore)

        val skillId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.saveSkill(
                command = "/plan-day",
                name = "Plan My Day",
                description = "Reads goals.md and creates top 3 tasks",
                instructions = "Read goals.md and ask what is on today.",
                requiredFiles = "goals.md"
            ).getOrThrow()
        }
        assertTrue(skillId.isNotBlank())

        withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.incrementSkillRunCount(skillId).getOrThrow()
        }

        val skills = withTimeout(FLOW_TIMEOUT_MS) {
            repository.observeSkills(uid).first { list -> list.any { it.id == skillId && it.runCount >= 1L } }
        }
        assertTrue(skills.any { it.command == "/plan-day" })
    }

    @Test
    fun getVaultNote_crossUserAccess_failsWithPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser(ALICE_EMAIL)
        val repository = JarvisVaultRepository(firestore)
        val noteId = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.saveVaultNote(
                fileName = "secret.md",
                title = "Secret",
                category = "memory",
                content = "Confidential"
            ).getOrThrow()
        }

        signInTestUser(BOB_EMAIL)
        val result = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.getVaultNoteById(noteId = noteId, userId = aliceUid)
        }
        assertTrue(result.isFailure)
        val firestoreEx = result.exceptionOrNull()?.unwrapFirestoreException()
        assertNotNull(firestoreEx)
        assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx?.code)
    }

    @Test
    fun observeVaultNotes_unauthenticatedUser_failsWithPermissionDenied() = runBlocking {
        val aliceUid = signInTestUser(ALICE_EMAIL)
        auth.signOut()
        val repository = JarvisVaultRepository(firestore)

        try {
            withTimeout(FLOW_TIMEOUT_MS) {
                repository.observeVaultNotes(aliceUid).first()
            }
            fail("Expected PERMISSION_DENIED for unauthenticated user")
        } catch (e: Exception) {
            val firestoreEx = e.unwrapFirestoreException()
            assertNotNull("Expected nested FirebaseFirestoreException, got $e", firestoreEx)
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED, firestoreEx?.code)
        }
    }

    private companion object {
        const val ALICE_EMAIL = "alice@jarvis.test"
        const val BOB_EMAIL = "bob@jarvis.test"
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 4000L
    }
}
