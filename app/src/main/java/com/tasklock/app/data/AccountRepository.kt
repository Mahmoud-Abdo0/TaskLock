package com.tasklock.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

enum class AccountResult { OK, BAD_USERNAME, WEAK_PASSWORD, WRONG_PASSWORD, NO_ACCOUNT, ALREADY_EXISTS }

/** Optional account that exists only in the local database. */
class AccountRepository(
    private val db: AppDatabase,
    private val engine: TaskEngine,
    private val iterations: Int = Pbkdf2.ITERATIONS,
) {
    private val scores = db.scores()

    val username: Flow<String?> = scores.observeProfile().map { it?.username }

    suspend fun create(username: String, password: String): AccountResult {
        if (!validName(username)) return AccountResult.BAD_USERNAME
        if (password.length < MIN_PASSWORD) return AccountResult.WEAK_PASSWORD
        val hash = hash(password)
        return engine.atomically {
            val profile = scores.profile() ?: UserProfile()
            if (profile.hasAccount) {
                AccountResult.ALREADY_EXISTS
            } else {
                scores.saveProfile(profile.withHash(hash).copy(username = username.trim()))
                AccountResult.OK
            }
        }
    }

    suspend fun changePassword(current: String, new: String): AccountResult {
        if (new.length < MIN_PASSWORD) return AccountResult.WEAK_PASSWORD
        verify(current).let { if (it != AccountResult.OK) return it }
        val hash = hash(new)
        return edit { it.withHash(hash) }
    }

    suspend fun changeUsername(password: String, username: String): AccountResult {
        if (!validName(username)) return AccountResult.BAD_USERNAME
        verify(password).let { if (it != AccountResult.OK) return it }
        return edit { it.copy(username = username.trim()) }
    }

    /** Removes only the name and password. Tasks, points and history stay. */
    suspend fun delete(password: String): AccountResult {
        verify(password).let { if (it != AccountResult.OK) return it }
        return edit { it.copy(username = null, passwordHash = null, passwordSalt = null, passwordIterations = 0) }
    }

    suspend fun verify(password: String): AccountResult {
        val profile = scores.profile()
        val hash = profile?.passwordHash
        val salt = profile?.passwordSalt
        if (profile == null || !profile.hasAccount || hash == null || salt == null) return AccountResult.NO_ACCOUNT
        val matches = withContext(Dispatchers.Default) {
            PasswordHasher.verify(password.toCharArray(), PasswordHasher.Hash(hash, salt, profile.passwordIterations))
        }
        return if (matches) AccountResult.OK else AccountResult.WRONG_PASSWORD
    }

    private suspend fun edit(change: (UserProfile) -> UserProfile): AccountResult = engine.atomically {
        val profile = scores.profile()
        if (profile == null || !profile.hasAccount) {
            AccountResult.NO_ACCOUNT
        } else {
            scores.saveProfile(change(profile))
            AccountResult.OK
        }
    }

    private suspend fun hash(password: String) =
        withContext(Dispatchers.Default) { PasswordHasher.hash(password.toCharArray(), iterations) }

    private fun validName(name: String) = name.trim().length in 2..30

    private fun UserProfile.withHash(hash: PasswordHasher.Hash) =
        copy(passwordHash = hash.hash, passwordSalt = hash.salt, passwordIterations = hash.iterations)

    companion object {
        const val MIN_PASSWORD = 8
    }
}
