package com.moviznow.app.data.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.google.firebase.auth.FirebaseAuth
import com.moviznow.app.BuildConfig
import com.moviznow.app.util.MovizNowDomains
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PlayBillingManager(private val appContext: Context) : PurchasesUpdatedListener {

    companion object {
        private const val TAG = "PlayBillingManager"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val _uiState = MutableStateFlow(PlayBillingUiState())
    val uiState: StateFlow<PlayBillingUiState> = _uiState.asStateFlow()

    private val productDetailsById = mutableMapOf<String, ProductDetails>()
    private var pendingPlanBasePlanIdByProduct = mutableMapOf<String, String>()
    private var isConnecting = false

    private val billingClient: BillingClient = BillingClient.newBuilder(appContext)
        .setListener(this)
        .enableAutoServiceReconnection()
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    fun startConnectionAndLoad() {
        if (billingClient.isReady) {
            querySubscriptionProducts()
            return
        }
        if (isConnecting) return
        isConnecting = true
        try {
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    isConnecting = false
                    if (result.responseCode == BillingClient.BillingResponseCode.OK) {
                        _uiState.update { it.copy(isConnected = true, errorMessage = null) }
                        querySubscriptionProducts()
                    } else {
                        Log.w(TAG, "Billing setup returned ${result.responseCode}: ${result.debugMessage}")
                        _uiState.update { it.copy(isConnected = false) }
                    }
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                    _uiState.update { it.copy(isConnected = false) }
                }
            })
        } catch (e: Exception) {
            isConnecting = false
            Log.w(TAG, "Failed to start BillingClient connection: ${e.message}")
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun querySubscriptionProducts() {
        if (!billingClient.isReady) {
            startConnectionAndLoad()
            return
        }

        _uiState.update { it.copy(isLoadingProducts = true) }

        val products = PlaySubscriptionCatalog.ALL_PRODUCT_IDS.map { productId ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }

        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(products)
            .build()

        billingClient.queryProductDetailsAsync(params) { result, queryProductDetailsResult ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                Log.w(TAG, "queryProductDetails failed: ${result.responseCode} ${result.debugMessage}")
                _uiState.update { it.copy(isLoadingProducts = false) }
                return@queryProductDetailsAsync
            }

            val unfetched = queryProductDetailsResult.unfetchedProductList
            if (unfetched.isNotEmpty()) {
                Log.w(TAG, "Unfetched Play products: ${unfetched.joinToString { "${it.productId}(${it.statusCode})" }}")
            }

            val productDetailsList = queryProductDetailsResult.productDetailsList
            val newOffers = mutableMapOf<String, PlayOfferInfo>()
            val hasBaseOfferByPlanId = mutableSetOf<String>()
            synchronized(productDetailsById) {
                productDetailsById.clear()
                productDetailsList.forEach { details ->
                    productDetailsById[details.productId] = details
                    val offerList = details.subscriptionOfferDetails.orEmpty()
                    offerList.forEach { offer ->
                        val basePlanId = offer.basePlanId
                        val planId = PlaySubscriptionCatalog.planIdForProductAndBasePlan(
                            details.productId,
                            basePlanId
                        ) ?: return@forEach

                        val isBaseOffer = offer.offerId.isNullOrBlank()
                        if (!isBaseOffer && planId in hasBaseOfferByPlanId) {
                            return@forEach
                        }

                        val pricingPhase = offer.pricingPhases.pricingPhaseList.lastOrNull()
                        val formattedPrice = pricingPhase?.formattedPrice.orEmpty()
                        if (formattedPrice.isNotBlank()) {
                            newOffers[planId] = PlayOfferInfo(
                                planId = planId,
                                productId = details.productId,
                                basePlanId = basePlanId,
                                formattedPrice = formattedPrice,
                                offerToken = offer.offerToken,
                                billingPeriod = pricingPhase?.billingPeriod.orEmpty()
                            )
                            if (isBaseOffer) {
                                hasBaseOfferByPlanId.add(planId)
                            }
                        }
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isLoadingProducts = false,
                    offersByPlanId = newOffers
                )
            }
        }
    }

    fun launchSubscriptionPurchase(
        activity: Activity,
        planId: String,
        firebaseUid: String?
    ) {
        if (firebaseUid.isNullOrBlank()) {
            _uiState.update {
                it.copy(errorMessage = "Please sign in to your MovizNow account before subscribing.")
            }
            return
        }

        if (!billingClient.isReady) {
            startConnectionAndLoad()
            _uiState.update {
                it.copy(errorMessage = "Connecting to Google Play Store. Please try again in a moment.")
            }
            return
        }

        val target = PlaySubscriptionCatalog.targetForPlanId(planId)
        if (target == null) {
            _uiState.update {
                it.copy(errorMessage = "Selected plan is not available on Google Play.")
            }
            return
        }

        val offer = _uiState.value.offersByPlanId[planId]
        val productDetails = synchronized(productDetailsById) { productDetailsById[target.productId] }

        if (offer == null || productDetails == null) {
            querySubscriptionProducts()
            _uiState.update {
                it.copy(
                    errorMessage = "Google Play subscription plans are not ready yet. Make sure the plan '${target.basePlanId}' is active in Play Console."
                )
            }
            return
        }

        synchronized(pendingPlanBasePlanIdByProduct) {
            pendingPlanBasePlanIdByProduct[target.productId] = target.basePlanId
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(productDetails)
            .setOfferToken(offer.offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .setObfuscatedAccountId(firebaseUid.trim().take(64))
            .build()

        _uiState.update { it.copy(isPurchasing = true, errorMessage = null, statusMessage = null) }

        val launchResult = billingClient.launchBillingFlow(activity, flowParams)
        if (launchResult.responseCode != BillingClient.BillingResponseCode.OK) {
            _uiState.update {
                it.copy(
                    isPurchasing = false,
                    errorMessage = when (launchResult.responseCode) {
                        BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED ->
                            "You already have this Google Play subscription. Tap Restore Purchase to sync it."
                        BillingClient.BillingResponseCode.USER_CANCELED -> null
                        else -> "Could not open Google Play checkout (${launchResult.debugMessage.ifBlank { "code ${launchResult.responseCode}" }})."
                    }
                )
            }
        }
    }

    override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                _uiState.update { it.copy(isPurchasing = false) }
                val list = purchases.orEmpty()
                if (list.isEmpty()) return
                list.forEach { purchase -> handlePurchase(purchase, isRestore = false) }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _uiState.update { it.copy(isPurchasing = false, statusMessage = null, errorMessage = null) }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                _uiState.update {
                    it.copy(
                        isPurchasing = false,
                        statusMessage = "Checking your existing Google Play subscription..."
                    )
                }
                restorePurchases(silent = false)
            }
            else -> {
                _uiState.update {
                    it.copy(
                        isPurchasing = false,
                        errorMessage = "Google Play purchase failed: ${result.debugMessage.ifBlank { "code ${result.responseCode}" }}"
                    )
                }
            }
        }
    }

    fun restorePurchases(silent: Boolean = false) {
        val currentUser = FirebaseAuth.getInstance().currentUser
        if (currentUser == null) {
            if (!silent) {
                _uiState.update {
                    it.copy(errorMessage = "Please sign in first to restore your Google Play subscription.")
                }
            }
            return
        }

        if (!billingClient.isReady) {
            if (!silent) {
                startConnectionAndLoad()
                _uiState.update {
                    it.copy(errorMessage = "Connecting to Google Play Store. Please try again.")
                }
            }
            return
        }

        if (!silent) {
            _uiState.update { it.copy(isRestoring = true, errorMessage = null, statusMessage = null) }
        }

        val queryParams = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        billingClient.queryPurchasesAsync(queryParams) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                if (!silent) {
                    _uiState.update {
                        it.copy(
                            isRestoring = false,
                            errorMessage = "Could not query Google Play purchases (code ${result.responseCode})."
                        )
                    }
                }
                return@queryPurchasesAsync
            }

            val validPurchases = purchases.filter {
                it.products.any { pid -> pid in PlaySubscriptionCatalog.ALL_PRODUCT_IDS }
            }

            if (validPurchases.isEmpty()) {
                if (!silent) {
                    _uiState.update {
                        it.copy(
                            isRestoring = false,
                            statusMessage = "No active Google Play subscription found for this account."
                        )
                    }
                }
                return@queryPurchasesAsync
            }

            scope.launch {
                try {
                    var syncedAny = false
                    var lastSuccessMessage: String? = null
                    var lastErrorMessage: String? = null
                    var pendingFound = false

                    for (purchase in validPurchases) {
                        when (purchase.purchaseState) {
                            Purchase.PurchaseState.PENDING -> {
                                pendingFound = true
                            }
                            Purchase.PurchaseState.PURCHASED -> {
                                val productId = purchase.products.firstOrNull { it in PlaySubscriptionCatalog.ALL_PRODUCT_IDS }
                                    ?: continue
                                val outcome = verifyPurchaseInternal(
                                    productId = productId,
                                    basePlanId = null,
                                    purchaseToken = purchase.purchaseToken,
                                    isRestore = true
                                )
                                if (outcome.success) {
                                    syncedAny = true
                                    lastSuccessMessage = outcome.message
                                } else {
                                    lastErrorMessage = outcome.message
                                }
                            }
                            else -> Unit
                        }
                    }

                    if (!silent) {
                        _uiState.update {
                            it.copy(
                                isRestoring = false,
                                isVerifying = false,
                                statusMessage = when {
                                    syncedAny -> lastSuccessMessage
                                    pendingFound -> "Your Google Play payment is pending confirmation. Your plan will activate automatically once completed."
                                    else -> null
                                },
                                errorMessage = if (!syncedAny && !pendingFound) lastErrorMessage else null
                            )
                        }
                    } else if (lastErrorMessage != null && !syncedAny) {
                        Log.w(TAG, "Silent restore verify skipped: $lastErrorMessage")
                    }
                } finally {
                    if (!silent) {
                        _uiState.update { it.copy(isRestoring = false, isVerifying = false) }
                    }
                }
            }
        }
    }

    private data class VerifyOutcome(val success: Boolean, val message: String)

    private fun handlePurchase(
        purchase: Purchase,
        isRestore: Boolean,
        silent: Boolean = false
    ) {
        when (purchase.purchaseState) {
            Purchase.PurchaseState.PENDING -> {
                if (!silent) {
                    _uiState.update {
                        it.copy(
                            statusMessage = "Your Google Play payment is pending confirmation. Your plan will activate automatically once completed."
                        )
                    }
                }
            }
            Purchase.PurchaseState.PURCHASED -> {
                val productId = purchase.products.firstOrNull { it in PlaySubscriptionCatalog.ALL_PRODUCT_IDS }
                    ?: return
                val basePlanHint = if (!isRestore) {
                    synchronized(pendingPlanBasePlanIdByProduct) {
                        pendingPlanBasePlanIdByProduct.remove(productId)
                    }
                } else {
                    null
                }
                scope.launch {
                    if (!silent) {
                        _uiState.update { it.copy(isVerifying = true, errorMessage = null) }
                    }
                    val outcome = verifyPurchaseInternal(
                        productId = productId,
                        basePlanId = basePlanHint,
                        purchaseToken = purchase.purchaseToken,
                        isRestore = isRestore
                    )
                    if (!silent) {
                        _uiState.update {
                            it.copy(
                                isVerifying = false,
                                statusMessage = if (outcome.success) outcome.message else null,
                                errorMessage = if (!outcome.success) outcome.message else null
                            )
                        }
                    } else if (!outcome.success) {
                        Log.w(TAG, "Silent verify skipped: ${outcome.message}")
                    }
                }
            }
            else -> Unit
        }
    }

    private suspend fun verifyPurchaseInternal(
        productId: String,
        basePlanId: String?,
        purchaseToken: String,
        isRestore: Boolean
    ): VerifyOutcome {
        return try {
            val currentUser = FirebaseAuth.getInstance().currentUser
                ?: throw IllegalStateException("Please sign in to activate your subscription.")

            val payload = JSONObject().apply {
                put("packageName", BuildConfig.APPLICATION_ID)
                put("productId", productId)
                if (!basePlanId.isNullOrBlank()) {
                    put("basePlanId", basePlanId)
                }
                put("purchaseToken", purchaseToken)
            }
            val payloadStr = payload.toString()

            suspend fun postVerify(forceRefresh: Boolean): Pair<Int, String> {
                val idToken = currentUser.getIdToken(forceRefresh).await()?.token
                    ?: throw IllegalStateException("Could not read sign-in session. Please try again.")
                val request = Request.Builder()
                    .url(MovizNowDomains.apiUrl("/api/play-billing/verify"))
                    .addHeader("Authorization", "Bearer $idToken")
                    .addHeader("Content-Type", "application/json")
                    .post(payloadStr.toRequestBody(JSON_MEDIA))
                    .build()
                return withContext(Dispatchers.IO) {
                    httpClient.newCall(request).execute().use { res ->
                        res.code to (res.body?.string().orEmpty())
                    }
                }
            }

            var (code, bodyText) = postVerify(forceRefresh = false)
            if (code == 401) {
                val retry = postVerify(forceRefresh = true)
                code = retry.first
                bodyText = retry.second
            }

            val json = runCatching { JSONObject(bodyText) }.getOrNull()
            if (code in 200..299 && json?.optBoolean("success") == true) {
                val planName = json.optString("planName", "Membership")
                val msg = if (isRestore) {
                    "Subscription synced: $planName is active!"
                } else {
                    "$planName activated via Google Play!"
                }
                VerifyOutcome(true, msg)
            } else {
                val errMsg = json?.optString("error")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Verification failed (HTTP $code)."
                VerifyOutcome(false, errMsg)
            }
        } catch (e: Exception) {
            Log.w(TAG, "verifyPurchaseInternal error: ${e.message}")
            VerifyOutcome(false, e.message ?: "Failed to verify Google Play purchase.")
        }
    }

    fun endConnection() {
        runCatching {
            if (billingClient.isReady) {
                billingClient.endConnection()
            }
        }
        _uiState.update { it.copy(isConnected = false) }
    }
}
