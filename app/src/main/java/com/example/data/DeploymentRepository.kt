package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class DeploymentRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun deploymentsCollection(uid: String) =
        db.collection("users").document(uid).collection("deployments")

    fun observeAllDeployments(userId: String): Flow<List<DeploymentEntry>> = flow {
        require(userId.isNotBlank()) { "Authenticated userId is required." }
        val path = "users/$userId/deployments"
        emitAll(
            deploymentsCollection(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DeploymentEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addDeployment(draft: DeploymentDraft): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/deployments"
        return try {
            val uid = requireUserId()
            val clean = draft.normalized()
            clean.validationError()?.let { throw IllegalArgumentException(it) }

            val docRef = deploymentsCollection(uid).document()
            docPath = docRef.path
            docRef.set(buildCreatePayload(uid, clean)).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateDeployment(entryId: String, draft: DeploymentDraft): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/deployments/$entryId"
        return try {
            val uid = requireUserId()
            require(entryId.isNotBlank()) { "Deployment ID must not be blank" }
            val clean = draft.normalized()
            clean.validationError()?.let { throw IllegalArgumentException(it) }

            val docRef = deploymentsCollection(uid).document(entryId)
            docPath = docRef.path

            val updates = mutableMapOf<String, Any>(
                "date" to clean.date,
                "name" to clean.name,
                "duty" to clean.duty,
                "location" to clean.location,
                "shift" to clean.shift,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (clean.notes != null) {
                updates["notes"] = clean.notes
            } else {
                updates["notes"] = FieldValue.delete()
            }

            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDeployment(entryId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/deployments/$entryId"
        return try {
            val uid = requireUserId()
            require(entryId.isNotBlank()) { "Deployment ID must not be blank" }
            val docRef = deploymentsCollection(uid).document(entryId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    /**
     * Exact parity with Apps Script `uploadData(newRows)`:
     * Replaces all existing deployment entries for every date present in `rows`,
     * then writes all new rows in chunked Firestore write batches.
     */
    suspend fun uploadAndReplaceByDates(rows: List<DeploymentDraft>): Result<UploadSummary> {
        var currentPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/deployments"
        return try {
            val uid = requireUserId()
            require(rows.isNotEmpty()) { "No valid rows to upload" }

            val normalizedRows = rows.map { row ->
                val clean = row.normalized()
                clean.validationError()?.let { throw IllegalArgumentException(it) }
                clean
            }

            val affectedDates = normalizedRows.map { it.date }.distinct().sorted()
            val colRef = deploymentsCollection(uid)
            currentPath = colRef.path

            val existingRefs = mutableListOf<DocumentReference>()
            for (date in affectedDates) {
                val snapshot = colRef.whereEqualTo("date", date).get().await()
                snapshot.documents.forEach { doc -> existingRefs.add(doc.reference) }
            }

            // Build ordered batch operations: delete old entries for affected dates, then insert new ones
            val operations = mutableListOf<Pair<DocumentReference, Map<String, Any>?>>()
            existingRefs.forEach { ref -> operations.add(ref to null) }
            normalizedRows.forEach { draft ->
                val newRef = colRef.document()
                operations.add(newRef to buildCreatePayload(uid, draft))
            }

            // Firestore limits a single WriteBatch to 500 operations; chunk safely at 400
            operations.chunked(MAX_BATCH_OPS).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { (ref, payload) ->
                    if (payload == null) {
                        batch.delete(ref)
                    } else {
                        batch.set(ref, payload)
                    }
                }
                batch.commit().await()
            }

            Result.success(
                UploadSummary(
                    uploadedCount = normalizedRows.size,
                    replacedCount = existingRefs.size,
                    affectedDates = affectedDates
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun deleteDeploymentsForDate(date: String): Result<Int> {
        var currentPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/deployments"
        return try {
            val uid = requireUserId()
            require(DeploymentDateUtils.isValidIsoDate(date)) { "Invalid date format" }
            val colRef = deploymentsCollection(uid)
            currentPath = colRef.path

            val snapshot = colRef.whereEqualTo("date", date).get().await()
            val refs = snapshot.documents.map { it.reference }
            refs.chunked(MAX_BATCH_OPS).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().await()
            }
            Result.success(refs.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, currentPath)
            Result.failure(e)
        }
    }

    private fun buildCreatePayload(uid: String, clean: DeploymentDraft): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to uid,
            "date" to clean.date,
            "name" to clean.name,
            "duty" to clean.duty,
            "location" to clean.location,
            "shift" to clean.shift,
            "notes" to clean.notes,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private companion object {
        const val MAX_BATCH_OPS = 400
    }
}
