package com.example.student_wallet.feature.scanner.common.image

import com.example.student_wallet.core.domain.repository.ReceiptLinks
import com.example.student_wallet.feature.scanner.debt.DebtStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** Only the explicit library action can detach a picture from every owner. */
class ReceiptDeletion(
    private val images: ReceiptImageStore,
    private val debts: DebtStore,
    private val links: ReceiptLinks,
) {
    private val lock = Mutex()

    suspend fun deleteOrphan(path: String) = withContext(NonCancellable) {
        lock.withLock {
            if (links.linkedIds(path).isEmpty() && debts.data.first().requests.none { it.receiptPath == path }) {
                if (!images.delete(path)) throw IOException("Cannot remove unused receipt")
            }
        }
    }

    suspend fun deleteEverywhere(path: String): Boolean = withContext(NonCancellable) {
        lock.withLock {
            val ids = links.detach(path)
            var requests = emptySet<String>()
            var removed = false
            try {
                debts.update { data ->
                    requests = data.requests.filter { it.receiptPath == path }.map { it.id }.toSet()
                    data.copy(requests = data.requests.map {
                        if (it.receiptPath == path) it.copy(receiptPath = null) else it
                    })
                }
                removed = images.delete(path)
                removed
            } finally {
                if (!removed) {
                    try {
                        links.restoreLinks(path, ids)
                    } finally {
                        if (requests.isNotEmpty()) debts.update { data ->
                            data.copy(requests = data.requests.map {
                                if (it.id in requests && it.receiptPath == null) it.copy(receiptPath = path) else it
                            })
                        }
                    }
                }
            }
        }
    }
}
