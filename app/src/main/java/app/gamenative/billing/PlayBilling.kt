package app.gamenative.billing

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateOf

/** Billing is not part of the Cerberus runtime. */
object PlayBilling {
    data class Plan(val tier: String, val price: String)

    sealed class PurchaseOutcome {
        data object Success : PurchaseOutcome()
        data object Cancelled : PurchaseOutcome()
        data class Failed(val message: String) : PurchaseOutcome()
    }

    val hasActivePlan = mutableStateOf(false)
    val cachedPlans = mutableStateOf<List<Plan>>(emptyList())

    fun isPlayInstall(context: Context): Boolean = false

    fun isPlayInstall(): Boolean = false

    fun enabled(context: Context): Boolean = false

    fun init(app: Application) = Unit

    suspend fun refresh() = Unit

    suspend fun plans(): List<Plan> = emptyList()

    suspend fun purchase(activity: Activity, plan: Plan): PurchaseOutcome =
        PurchaseOutcome.Failed("Billing is not available")

    suspend fun linkAccount(accountId: String) = Unit

    suspend fun unlinkAccount() = Unit
}
