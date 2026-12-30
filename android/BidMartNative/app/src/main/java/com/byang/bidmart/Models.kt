package com.byang.bidmart

import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

private val moneyIds = AtomicLong(100)
fun nextLocalId(): Long = moneyIds.incrementAndGet()

fun JSONObject.hasValue(key: String): Boolean = has(key) && !isNull(key)
fun JSONObject.text(key: String, fallback: String = ""): String = if (hasValue(key)) optString(key, fallback) else fallback
fun JSONObject.flag(key: String): Boolean {
    val v = opt(key)
    return v == true || v == 1 || v == 1L || v == "1" || v == "true"
}
fun JSONObject.intValue(key: String, fallback: Int = 0): Int {
    if (!hasValue(key)) return fallback
    return when (val v = opt(key)) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: fallback
        is Boolean -> if (v) 1 else 0
        else -> fallback
    }
}
fun JSONObject.doubleOrNull(key: String): Double? {
    if (!hasValue(key)) return null
    val v = opt(key)
    return when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }
}
fun JSONObject.objOrNull(key: String): JSONObject? = if (hasValue(key) && opt(key) is JSONObject) optJSONObject(key) else null
fun JSONObject.arrOrNull(key: String): JSONArray? = if (hasValue(key) && opt(key) is JSONArray) optJSONArray(key) else null

fun JSONArray.stringList(): List<String> {
    val out = ArrayList<String>()
    for (i in 0 until length()) {
        val v = opt(i)
        if (v != null && v != JSONObject.NULL) out.add(v.toString())
    }
    return out
}

data class Money(
    val currency: String = "CNY",
    val amount: Double = 0.0,
    val method: String = "",
    val note: String = "",
    val eid: Long = nextLocalId(),
    val mergeTarget: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("currency", currency)
        put("amount", amount)
        put("method", method)
        put("note", note)
        if (mergeTarget.isNotBlank()) put("merge_target", mergeTarget)
    }
    companion object {
        fun fromJson(o: JSONObject?): Money? {
            if (o == null) return null
            return Money(
                currency = o.text("currency", "CNY").uppercase(),
                amount = o.doubleOrNull("amount") ?: 0.0,
                method = o.text("method"), note = o.text("note"),
                mergeTarget = o.text("merge_target"),
            )
        }
        fun list(a: JSONArray?): List<Money> {
            if (a == null) return emptyList()
            val out = ArrayList<Money>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                fromJson(o)?.let { out.add(it) }
            }
            return out
        }
    }
}

data class FlowStep(val title: String = "") {
    fun toJson(): JSONObject = JSONObject().put("title", title)
    companion object {
        fun list(a: JSONArray?): List<FlowStep> {
            if (a == null) return emptyList()
            val out = ArrayList<FlowStep>()
            for (i in 0 until a.length()) {
                val v = a.opt(i)
                when (v) {
                    is JSONObject -> out.add(FlowStep(v.text("title")))
                    is String -> out.add(FlowStep(v))
                }
            }
            return out
        }
    }
}

data class User(val id: Int = 0, val username: String = "", val displayName: String = "", val phone: String = "", val role: String = "") {
    val roleLabel: String
        get() = when (role) {
            "superadmin" -> "超级管理员"; "admin" -> "管理员"; "manager" -> "主管"; "sales" -> "业务员"; "finance" -> "财务"; else -> role.ifBlank { "成员" }
        }
    companion object {
        fun fromJson(o: JSONObject): User = User(
            id = o.intValue("id"), username = o.text("username"), phone = o.text("phone", o.text("username")),
            displayName = o.text("display_name", o.text("username")), role = o.text("role"),
        )
    }
}

data class Attachment(
    val id: Int = 0, val filename: String = "", val size: Long = 0, val mime: String = "",
    val kind: String = "document", val description: String = "", val createdAt: String = "",
    val canDownload: Boolean = true, val url: String? = null, val downloadUrl: String? = null,
) {
    val ext: String get() = filename.substringAfterLast('.', "").uppercase().take(4).ifBlank { "FILE" }
    val isImage get() = kind == "image" || mime.startsWith("image/")
    val isVideo get() = kind == "video" || mime.startsWith("video/")
    val isPdf get() = mime == "application/pdf" || filename.lowercase().endsWith(".pdf")

    companion object {
        fun fromJson(o: JSONObject): Attachment = Attachment(
            id = o.intValue("id"), filename = o.text("filename"), size = o.optLong("size", 0),
            mime = o.text("mime"), kind = o.text("kind", "document"), description = o.text("description"), createdAt = o.text("created_at"),
            canDownload = o.optBoolean("can_download", true),
            url = o.text("url").ifBlank { null }, downloadUrl = o.text("download_url").ifBlank { null },
        )
        fun list(a: JSONArray?): List<Attachment> {
            if (a == null) return emptyList()
            val out = ArrayList<Attachment>()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(fromJson(it)) }
            return out
        }
    }
}

data class ShareInfo(
    val id: Int = 0, val listingId: Int = 0,
    val token: String = "", val url: String = "", val allowDownload: Boolean = false,
    val hideCommissionAmount: Boolean = true, val hideRebateAmount: Boolean = true,
    val showRebateSide: Boolean = true, val expiresAt: String? = null, val revoked: Boolean = false,
    val viewCount: Int = 0, val createdAt: String = "", val buyerLabel: String = "",
    val priceMode: String = "legacy", val formulaText: String = "", val status: String = "",
    val traceCode: String = "", val sharerName: String = "", val isLegacy: Boolean = false,
    val createdById: Int = 0,
    val extraCommissionMoney: List<Money> = emptyList(), val baseCommissionMoney: List<Money> = emptyList(),
    val pricingTotalMoney: List<Money> = emptyList(), val pricingMainMoney: List<Money> = emptyList(),
    val pricingUnit: String = "", val pricingAllBuyerRebate: Boolean = false,
    val pricingCapOverMode: String = "split",
) {
    val active: Boolean get() = !revoked && status != "revoked" && status != "expired"
    companion object {
        fun fromJson(o: JSONObject): ShareInfo {
            val pricing = o.objOrNull("pricing")
            val pricingMain = Money.list(pricing?.arrOrNull("main_money"))
            val pricingTotal = Money.list(pricing?.arrOrNull("total_money"))
            val showCommission = pricing?.optBoolean("show_commission", true) ?: true
            val pricingLines = pricing?.arrOrNull("lines")
            val visibleLineMoney = if (!showCommission || pricingLines == null) emptyList() else {
                (0 until pricingLines.length()).flatMap { i -> Money.list(pricingLines.optJSONObject(i)?.arrOrNull("money")) }
            }
            val pricingUnit = pricing?.let { p ->
                val basis = p.text("price_basis")
                val extraBasis = p.text("extra_basis")
                val capUnit = p.text("rebate_cap_unit")
                if (basis == "unit" || extraBasis == "unit" || capUnit.isNotBlank()) p.text("quantity_unit").ifBlank { capUnit } else ""
            }.orEmpty()
            val pricingAllBuyer = pricing?.optBoolean("all_buyer_rebate", false) ?: false
            val pricingCapOverMode = pricing?.text("cap_over_mode", "split").orEmpty().ifBlank { "split" }
            return ShareInfo(
                id = o.intValue("id"), listingId = o.intValue("listing_id"),
                token = o.text("token"), url = o.text("url"), allowDownload = o.optBoolean("allow_download", false),
                hideCommissionAmount = o.optBoolean("hide_commission_amount", true),
                hideRebateAmount = o.optBoolean("hide_rebate_amount", true),
                showRebateSide = o.optBoolean("show_rebate_side", true),
                expiresAt = o.text("expires_at").ifBlank { null }, revoked = o.optBoolean("revoked", false),
                viewCount = o.intValue("view_count"), createdAt = o.text("created_at"),
                buyerLabel = o.text("buyer_label"), priceMode = o.text("price_mode", "legacy").ifBlank { "legacy" },
                formulaText = o.text("formula_text"), status = o.text("status"),
                traceCode = o.text("trace_code"), sharerName = o.text("sharer_name"),
                isLegacy = o.optBoolean("is_legacy", o.text("price_mode", "legacy").ifBlank { "legacy" } == "legacy"),
                createdById = o.intValue("created_by_id"),
                extraCommissionMoney = Money.list(o.arrOrNull("extra_commission_money")),
                baseCommissionMoney = Money.list(o.arrOrNull("base_commission_money")),
                pricingTotalMoney = if (pricingTotal.isNotEmpty()) pricingTotal else sumMoneyParts(pricingMain, visibleLineMoney),
                pricingMainMoney = pricingMain,
                pricingUnit = pricingUnit,
                pricingAllBuyerRebate = pricingAllBuyer,
                pricingCapOverMode = pricingCapOverMode,
            )
        }
        fun list(a: JSONArray?): List<ShareInfo> {
            if (a == null) return emptyList()
            val out = ArrayList<ShareInfo>()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(fromJson(it)) }
            return out
        }
    }
}

data class AccountOption(
    val id: Int = 0, val displayName: String = "",
) {
    companion object {
        fun list(a: JSONArray?): List<AccountOption> {
            if (a == null) return emptyList()
            val out = ArrayList<AccountOption>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(AccountOption(o.intValue("id"), o.text("display_name")))
            }
            return out
        }
    }
}

data class QuoteCounts(
    val all: Int = 0, val active: Int = 0, val revoked: Int = 0, val expired: Int = 0,
) {
    companion object {
        fun fromJson(o: JSONObject?): QuoteCounts = if (o == null) QuoteCounts() else QuoteCounts(
            all = o.intValue("all"), active = o.intValue("active"),
            revoked = o.intValue("revoked"), expired = o.intValue("expired"),
        )
    }
}

data class QuoteListState(
    val items: List<ShareInfo> = emptyList(),
    val total: Int = 0, val page: Int = 1, val pages: Int = 1, val pageSize: Int = 5,
    val counts: QuoteCounts = QuoteCounts(), val filteredCounts: QuoteCounts = QuoteCounts(),
    val status: String = "active", val query: String = "", val sort: String = "newest",
    val loading: Boolean = false, val error: String? = null,
)

data class QuoteNotice(
    val id: Int = 0, val buyer: String = "", val creator: String = "",
)

data class BuyerRequirementItem(
    val text: String = "", val level: String = "hard", val category: String = "其他", val visibility: String = "public",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("text", text); put("level", level); put("category", category); put("visibility", visibility)
    }
    companion object {
        fun fromJson(o: JSONObject): BuyerRequirementItem = BuyerRequirementItem(
            text = o.text("text"), level = o.text("level", "hard").ifBlank { "hard" },
            category = o.text("category", "其他").ifBlank { "其他" },
            visibility = o.text("visibility", "internal").ifBlank { "internal" },
        )
        fun list(a: JSONArray?): List<BuyerRequirementItem> {
            if (a == null) return emptyList()
            val out = ArrayList<BuyerRequirementItem>()
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(fromJson(it)) }
            return out
        }
    }
}

data class BuyerProfile(
    val tradeStructure: String = "", val rebatePreferSell: Boolean = false, val rebateAcceptBuy: Boolean = false,
    val finalBuyerInternal: String = "", val signingCompany: String = "", val paymentParty: String = "",
    val agentAgreementConfirm: Boolean = false, val finalBuyerNotSign: Boolean = false,
    val licenseNotOnline: Boolean = false, val onsiteVerification: Boolean = false,
    val expectedDelivery: String = "", val paymentTerms: String = "", val invoiceRequirement: String = "",
    val externalRequirements: String = "", val internalNote: String = "",
    val requirements: List<BuyerRequirementItem> = emptyList(),
) {
    fun isEmpty(): Boolean = tradeStructure.isBlank() && !rebatePreferSell && !rebateAcceptBuy && requirements.isEmpty() &&
        finalBuyerInternal.isBlank() && signingCompany.isBlank() && externalRequirements.isBlank() && internalNote.isBlank()
    fun toJson(): JSONObject = JSONObject().apply {
        put("trade_structure", tradeStructure); put("rebate_prefer_sell", rebatePreferSell); put("rebate_accept_buy", rebateAcceptBuy)
        put("final_buyer_internal", finalBuyerInternal); put("signing_company", signingCompany); put("payment_party", paymentParty)
        put("agent_agreement_confirm", agentAgreementConfirm); put("final_buyer_not_sign", finalBuyerNotSign)
        put("license_not_online", licenseNotOnline); put("onsite_verification", onsiteVerification)
        put("expected_delivery", expectedDelivery); put("payment_terms", paymentTerms); put("invoice_requirement", invoiceRequirement)
        put("external_requirements", externalRequirements); put("internal_note", internalNote)
        put("requirements", JSONArray().also { a -> requirements.forEach { a.put(it.toJson()) } })
    }
    companion object {
        fun fromJson(o: JSONObject?): BuyerProfile {
            if (o == null) return BuyerProfile()
            return BuyerProfile(
                tradeStructure = o.text("trade_structure"), rebatePreferSell = o.flag("rebate_prefer_sell"),
                rebateAcceptBuy = o.flag("rebate_accept_buy"), finalBuyerInternal = o.text("final_buyer_internal"),
                signingCompany = o.text("signing_company"), paymentParty = o.text("payment_party"),
                agentAgreementConfirm = o.flag("agent_agreement_confirm"), finalBuyerNotSign = o.flag("final_buyer_not_sign"),
                licenseNotOnline = o.flag("license_not_online"), onsiteVerification = o.flag("onsite_verification"),
                expectedDelivery = o.text("expected_delivery"), paymentTerms = o.text("payment_terms"),
                invoiceRequirement = o.text("invoice_requirement"), externalRequirements = o.text("external_requirements"),
                internalNote = o.text("internal_note"), requirements = BuyerRequirementItem.list(o.arrOrNull("requirements")),
            )
        }
    }
}

data class ConfigItem(
    val seq: Int = 0, val sourceSeq: Int? = null, val category: String = "", val partNo: String = "",
    val description: String = "", val qty: Double = 0.0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("seq", seq); put("category", category); put("part_no", partNo); put("description", description); put("qty", qty)
        if (sourceSeq != null) put("source_seq", sourceSeq)
    }
    companion object {
        fun list(a: JSONArray?): List<ConfigItem> {
            val out = ArrayList<ConfigItem>()
            if (a == null) return out
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(ConfigItem(o.intValue("seq", i + 1), if (o.hasValue("source_seq")) o.intValue("source_seq") else null, o.text("category"), o.text("part_no"), o.text("description"), o.doubleOrNull("qty") ?: 0.0))
            }
            return out
        }
    }
}

data class ConfigSheet(
    val title: String = "", val subtitle: String = "", val scope: String = "", val source: String = "",
    val highlights: List<String> = emptyList(), val items: List<ConfigItem> = emptyList(), val notes: List<String> = emptyList(),
    val otherItems: List<ConfigItem> = emptyList(), val sourceItemCount: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title); put("subtitle", subtitle); put("scope", scope); put("source", source)
        put("highlights", JSONArray().also { a -> highlights.forEach { a.put(it) } })
        put("items", JSONArray().also { a -> items.forEach { a.put(it.toJson()) } })
        put("other_items", JSONArray().also { a -> otherItems.forEach { a.put(it.toJson()) } })
        put("notes", JSONArray().also { a -> notes.forEach { a.put(it) } })
        if (sourceItemCount > 0) put("source_item_count", sourceItemCount)
    }
    companion object {
        fun fromJson(o: JSONObject?): ConfigSheet = if (o == null) ConfigSheet() else ConfigSheet(
            title = o.text("title"), subtitle = o.text("subtitle"), scope = o.text("scope"), source = o.text("source"),
            highlights = o.arrOrNull("highlights")?.stringList() ?: emptyList(),
            items = ConfigItem.list(o.arrOrNull("items")), notes = o.arrOrNull("notes")?.stringList() ?: emptyList(),
            otherItems = ConfigItem.list(o.arrOrNull("other_items")), sourceItemCount = o.intValue("source_item_count"),
        )
    }
}

data class Listing(
    val id: Int = 0, val code: String = "", val direction: String = "sell", val status: String = "active", val isFeatured: Boolean = false,
    val supplyType: String = "spot", val supplyCycle: String = "",
    val title: String = "", val brand: String = "", val gpuModel: String = "", val gpuCategory: String = "",
    val spec: String = "", val cxVersion: String = "", val productForm: String = "",
    val goodsTags: List<String> = emptyList(), val configSheet: ConfigSheet = ConfigSheet(),
    val quantity: Double? = null, val quantityUnit: String = "台",
    val quantityMin: Double? = null, val quantityMax: Double? = null,
    val canSplit: Boolean = false, val splitMin: Double? = null, val priceBasis: String = "pending",
    val mainMoney: List<Money> = emptyList(), val commissionMoney: List<Money> = emptyList(),
    val rebateSide: String = "pending",
    val rebateMoney: List<Money> = emptyList(), val rebateCapMoney: List<Money> = emptyList(), val capMoney: List<Money> = emptyList(),
    val invoiceMode: String = "",
    val tradeLocation: String = "",
    val tradeLocationType: String = "pending",
    val tradeLocationRegion: String = "", val tradeLocationCity: String = "", val tradeLocationNote: String = "",
    val tradeTime: String = "", val tradeDates: List<String> = emptyList(), val validUntil: String = "",
    val tradeTags: List<String> = emptyList(), val requirements: List<String> = emptyList(), val saleNotes: List<String> = emptyList(),
    val flowSteps: List<FlowStep> = emptyList(),
    val buyerProfile: BuyerProfile = BuyerProfile(),
    val rawText: String = "", val infoSource: String = "", val source: String = "",
    val infoSourceUserId: Int? = null,
    val ownerId: Int? = null, val ownerName: String = "", val createdAt: String = "", val updatedAt: String = "",
    val deleted: Boolean = false,
    val attachments: List<Attachment> = emptyList(), val matches: List<MatchItem> = emptyList(),
    val share: ShareInfo? = null, val quotes: List<ShareInfo> = emptyList(),
    val matchCount: Int = 0, val warnings: List<String> = emptyList(),
    val canManage: Boolean = false, val canDelete: Boolean = false, val canEditSource: Boolean = true,
) {
    fun displayTitle(): String = title.ifBlank {
        listOf(brand, gpuModel, spec).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "待确认型号" }
    }
    fun quantityText(): String {
        var mn = quantityMin; var mx = quantityMax
        if (mn == null && mx == null) { mn = quantity; mx = quantity }
        val unit = quantityUnit.ifBlank { "台" }
        if (mn == null && mx == null) return "数量待确认"
        if (quantityMin != null && quantityMax == null && quantity == null) return "${formatNumber(quantityMin)} ${unit}起订"
        val a = formatNumber(mn ?: mx ?: 0.0); val b = formatNumber(mx ?: mn ?: 0.0)
        return if (a == b) "$a $unit" else "$a–$b $unit"
    }
    fun isModule(): Boolean = productForm == "模组"
    fun mainRebateCap(): Money? = rebateCapMoney.firstOrNull { it.amount > 0 }
    /** External total for supply-board cards: visible main contract + original commission, summed per currency. */
    fun totalMoney(): List<Money> = sumMoneyParts(mainMoney, if (direction == "sell") commissionMoney else emptyList())
    /** Buyer-side handshake summary; sell listings continue to use "可拆". */
    fun handshakeText(): String {
        if (!canSplit) return "不同意握手单"
        val unit = quantityUnit.ifBlank { "台" }
        return splitMin?.let { "同意握手单 ${formatNumber(it)} $unit" } ?: "同意握手单（数量待补充）"
    }
    fun locationText(): String = if (tradeLocation.isNotBlank()) tradeLocation.trim() else when (tradeLocationType) {
        "domestic" -> "国内" + listOf(tradeLocationCity, tradeLocationRegion).filter { it.isNotBlank() && it != "中国内地" }.firstOrNull()?.let { " · $it" }.orEmpty()
        "overseas" -> "海外" + listOf(tradeLocationRegion, tradeLocationCity).filter { it.isNotBlank() }.firstOrNull()?.let { " · $it" }.orEmpty()
        else -> "交易地待确认"
    }
    fun flowText(): String = flowSteps.joinToString(" → ") { it.title }.ifBlank { "未填写交易流程" }
    fun cxLabel(): String = when (cxVersion) { "CX7" -> "CX7"; "CX8" -> "CX8"; "N/A" -> "不适用"; else -> "待确认" }
    fun isFuturesSupply(): Boolean = direction == "sell" && supplyType == "futures"
    fun supplyTypeLabel(): String = if (isFuturesSupply()) "期货" else "现货"
    fun supplyCycleText(): String = if (isFuturesSupply()) supplyCycle.trim() else ""
    fun tradeDateSummary(): String = when {
        tradeDates.size > 1 -> "${tradeDates.size} 个可交易日"
        tradeDates.size == 1 -> "${tradeDateShort(tradeDates[0])} 可交易"
        else -> tradeTime
    }
    /** 信息来源 = 创建人显示名；旧数据若误含手机号则绝不展示。 */
    fun creatorName(): String {
        val name = ownerName.trim()
        val compact = name.replace(" ", "").replace("-", "")
        return if (name.isNotBlank() && !Regex("1[3-9]\\d{9}").containsMatchIn(compact)) name else "未命名用户"
    }
    fun currencies(): List<String> = (mainMoney + commissionMoney + capMoney)
        .map { it.currency }.filter { it.isNotBlank() }.distinct()

    fun toPayload(): JSONObject {
        fun moneyArray(items: List<Money>): JSONArray = JSONArray().also { a -> items.forEach { a.put(it.toJson()) } }
        fun stringArray(items: List<String>): JSONArray = JSONArray().also { a -> items.forEach { a.put(it) } }
        return JSONObject().apply {
            val buyer = if (direction == "buy") buyerProfile else BuyerProfile()
            put("direction", direction); put("status", status); put("title", displayTitle())
            put("is_featured", isFeatured)
            put("supply_type", if (direction == "sell") supplyType.ifBlank { "spot" } else "")
            put("supply_cycle", if (isFuturesSupply()) supplyCycle.trim() else "")
            put("config_sheet", configSheet.toJson())
            put("brand", brand); put("gpu_model", gpuModel); put("gpu_category", gpuCategory)
            put("spec", spec); put("cx_version", cxVersion); put("product_form", productForm)
            put("goods_tags", stringArray(goodsTags))
            val moduleSell = direction == "sell" && productForm == "模组"
            put("quantity", if (moduleSell) JSONObject.NULL else (quantity ?: JSONObject.NULL))
            put("quantity_unit", quantityUnit.ifBlank { if (moduleSell) "套" else "台" })
            put("quantity_min", quantityMin ?: JSONObject.NULL)
            put("quantity_max", if (moduleSell) JSONObject.NULL else (quantityMax ?: JSONObject.NULL))
            put("can_split", if (direction == "buy" && !canSplit) false else canSplit)
            put("split_min", if (direction == "buy" && !canSplit) JSONObject.NULL else (splitMin ?: JSONObject.NULL))
            put("price_basis", priceBasis)
            put("main_money", moneyArray(mainMoney)); put("commission_money", moneyArray(if (direction == "buy") emptyList() else commissionMoney))
            put("rebate_side", if (direction == "buy") {
                when { buyer.rebatePreferSell -> "sell"; buyer.rebateAcceptBuy -> "buy"; else -> "pending" }
            } else rebateSide)
            put("rebate_money", moneyArray(rebateMoney))
            put("rebate_cap_money", moneyArray(if (direction == "sell") rebateCapMoney else emptyList()))
            put("cap_money", moneyArray(capMoney))
            put("invoice_mode", invoiceMode)
            put("trade_location", tradeLocation.trim())
            put("trade_time", tradeTime); put("trade_dates", stringArray(tradeDates)); put("valid_until", validUntil)
            put("trade_tags", stringArray(tradeTags)); put("requirements", stringArray(requirements))
            put("sale_notes", stringArray(if (direction == "sell") saleNotes else emptyList()))
            put("flow_steps", JSONArray().also { a -> flowSteps.forEach { a.put(it.toJson()) } })
            put("buyer_profile", buyer.toJson())
            put("raw_text", rawText)
            put("info_source", infoSource)
            put("info_source_user_id", infoSourceUserId ?: JSONObject.NULL)
        }
    }

    companion object {
        fun fromJson(o: JSONObject): Listing {
            val share = o.objOrNull("share")?.let { ShareInfo.fromJson(it) }
            val attachments = Attachment.list(o.arrOrNull("attachments"))
            val matchArray = o.arrOrNull("matches")
            val matches = ArrayList<MatchItem>()
            if (matchArray != null) for (i in 0 until matchArray.length()) {
                matchArray.optJSONObject(i)?.let { matches.add(MatchItem.fromJson(it)) }
            }
            val warn = o.arrOrNull("warnings")?.stringList() ?: emptyList()
            val dir = o.text("direction", "sell")
            val supplyTypeRaw = o.text("supply_type")
            val canManageFirst = o.flag("can_manage")
            return Listing(
                id = o.intValue("id"), code = o.text("code"), direction = dir,
                status = o.text("status", "pending"), isFeatured = o.flag("is_featured"), title = o.text("title"), brand = o.text("brand"),
                supplyType = if (dir == "sell") supplyTypeRaw.ifBlank { "spot" } else "",
                supplyCycle = if (dir == "sell" && supplyTypeRaw == "futures") o.text("supply_cycle") else "",
                gpuModel = o.text("gpu_model"), gpuCategory = o.text("gpu_category"), spec = o.text("spec"),
                productForm = o.text("product_form"), goodsTags = o.arrOrNull("goods_tags")?.stringList() ?: emptyList(),
                cxVersion = o.text("cx_version"), configSheet = ConfigSheet.fromJson(o.objOrNull("config_sheet")), quantity = o.doubleOrNull("quantity"),
                quantityUnit = o.text("quantity_unit", "台").ifBlank { "台" },
                quantityMin = o.doubleOrNull("quantity_min"), quantityMax = o.doubleOrNull("quantity_max"),
                canSplit = o.flag("can_split"), splitMin = o.doubleOrNull("split_min"),
                priceBasis = o.text("price_basis", "pending").ifBlank { "pending" },
                mainMoney = Money.list(o.arrOrNull("main_money")),
                commissionMoney = if (dir == "buy") emptyList() else Money.list(o.arrOrNull("commission_money")),
                rebateSide = o.text("rebate_side", "pending").ifBlank { "pending" },
                rebateMoney = Money.list(o.arrOrNull("rebate_money")),
                rebateCapMoney = Money.list(o.arrOrNull("rebate_cap_money")),
                capMoney = Money.list(o.arrOrNull("cap_money")),
                invoiceMode = o.text("invoice_mode"),
                tradeLocation = o.text("trade_location"),
                tradeLocationType = o.text("trade_location_type", "pending").ifBlank { "pending" },
                tradeLocationRegion = o.text("trade_location_region"),
                tradeLocationCity = o.text("trade_location_city"), tradeLocationNote = o.text("trade_location_note"),
                tradeTime = o.text("trade_time"),
                tradeDates = o.arrOrNull("trade_dates")?.stringList() ?: emptyList(), validUntil = o.text("valid_until"),
                tradeTags = o.arrOrNull("trade_tags")?.stringList() ?: emptyList(),
                requirements = o.arrOrNull("requirements")?.stringList() ?: emptyList(),
                saleNotes = o.arrOrNull("sale_notes")?.stringList() ?: emptyList(),
                flowSteps = FlowStep.list(o.arrOrNull("flow_steps")),
                buyerProfile = BuyerProfile.fromJson(o.objOrNull("buyer_profile")),
                rawText = o.text("raw_text"), infoSource = o.text("info_source"), source = o.text("source"),
                infoSourceUserId = if (o.hasValue("info_source_user_id")) o.intValue("info_source_user_id") else null,
                ownerId = if (o.hasValue("owner_id")) o.intValue("owner_id") else null,
                ownerName = o.text("owner_name"), createdAt = o.text("created_at"), updatedAt = o.text("updated_at"),
                deleted = o.flag("deleted"), attachments = attachments, matches = matches, share = share,
                quotes = ShareInfo.list(o.arrOrNull("quotes")),
                matchCount = o.intValue("match_count", matches.size), warnings = warn,
                canManage = canManageFirst,
                canDelete = o.optBoolean("can_delete", canManageFirst),
                canEditSource = o.optBoolean("can_edit_source", true),
            )
        }
    }
}

data class MatchItem(
    val key: String = "", val supplyId: Int = 0, val demandId: Int = 0, val score: Int = 0,
    val reasons: List<String> = emptyList(), val watchouts: List<String> = emptyList(),
    val supply: Listing = Listing(), val demand: Listing = Listing(),
) {
    companion object {
        fun fromJson(o: JSONObject): MatchItem = MatchItem(
            key = o.text("key"), supplyId = o.intValue("supply_id"), demandId = o.intValue("demand_id"),
            score = o.intValue("score"), reasons = o.arrOrNull("reasons")?.stringList() ?: emptyList(),
            watchouts = o.arrOrNull("watchouts")?.stringList() ?: emptyList(),
            supply = o.objOrNull("supply")?.let { Listing.fromJson(it) } ?: Listing(),
            demand = o.objOrNull("demand")?.let { Listing.fromJson(it) } ?: Listing(),
        )
    }
}

data class Dashboard(
    val total: Int = 0, val sell: Int = 0, val buy: Int = 0, val todayNew: Int = 0,
    val pendingReview: Int = 0, val pendingMatches: Int = 0, val matchesHigh: Int = 0, val pendingDeletions: Int = 0,
    val topListings: List<Listing> = emptyList(),
) {
    companion object {
        fun fromJson(o: JSONObject): Dashboard = Dashboard(
            total = o.intValue("total"), sell = o.intValue("sell"), buy = o.intValue("buy"),
            todayNew = o.intValue("today_new"), pendingReview = o.intValue("pending_review"),
            pendingMatches = o.intValue("pending_matches"), matchesHigh = o.intValue("matches_high"), pendingDeletions = o.intValue("pending_deletions"),
            topListings = o.arrOrNull("top_listings")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let { j -> Listing.fromJson(j) } }
            } ?: emptyList(),
        )
    }
}

data class DeletionItem(
    val id: Int = 0, val code: String = "", val title: String = "", val ownerName: String = "",
    val deletedAt: String = "", val deletedByName: String = "", val createdAt: String = "",
    val attachments: Int = 0, val files: Int = 0, val shares: Int = 0, val auditLogs: Int = 0,
) {
    companion object {
        fun fromJson(o: JSONObject): DeletionItem = DeletionItem(
            id = o.intValue("id"), code = o.text("code"), title = o.text("title"), ownerName = o.text("owner_name"),
            deletedAt = o.text("deleted_at"), deletedByName = o.text("deleted_by_name"), createdAt = o.text("created_at"),
            attachments = o.intValue("attachments"), files = o.intValue("files"), shares = o.intValue("shares"), auditLogs = o.intValue("audit_logs"),
        )
    }
}

data class ModelItem(
    val id: Int = 0, val name: String = "", val category: String = "GPU 服务器",
    val aliases: List<String> = emptyList(), val unit: String = "台", val active: Boolean = true,
    val sortOrder: Int = 100, val usageCount: Int = 0,
) {
    companion object {
        fun fromJson(o: JSONObject): ModelItem = ModelItem(
            id = o.intValue("id"), name = o.text("name"), category = o.text("category", "GPU 服务器"),
            aliases = o.arrOrNull("aliases")?.stringList() ?: emptyList(), unit = o.text("unit", "台"),
            active = o.flag("active"), sortOrder = o.intValue("sort_order", 100), usageCount = o.intValue("usage_count"),
        )
    }
}

data class Facets(val all: Int = 0, val sell: Int = 0, val buy: Int = 0)

data class ListingFilters(
    val q: String = "", val direction: String = "", val models: Set<String> = emptySet(),
    val currencies: Set<String> = emptySet(), val comboOnly: Boolean = false,
    val location: String = "", val rebate: String = "", val status: String = "", val sort: String = "smart",
) {
    val activeCount: Int
        get() = (if (models.isNotEmpty()) 1 else 0) + (if (currencies.isNotEmpty()) 1 else 0) +
            (if (comboOnly) 1 else 0) + (if (location.isNotBlank()) 1 else 0) +
            (if (rebate.isNotBlank()) 1 else 0) + (if (status.isNotBlank()) 1 else 0) +
            (if (sort != "smart") 1 else 0)
}


data class FileItem(
    val id: Int = 0, val listingId: Int = 0, val listingCode: String = "", val listingTitle: String = "",
    val direction: String = "", val gpuModel: String = "", val filename: String = "", val size: Long = 0,
    val mime: String = "", val kind: String = "document", val createdAt: String = "",
    val downloadUrl: String = "", val url: String = "", val canDownload: Boolean = true,
) {
    fun toAttachment(): Attachment = Attachment(
        id = id, filename = filename, size = size, mime = mime, kind = kind, createdAt = createdAt,
        canDownload = canDownload, url = url.ifBlank { null }, downloadUrl = downloadUrl.ifBlank { null },
    )
    val ext: String get() = filename.substringAfterLast('.', "").uppercase().take(4).ifBlank { "FILE" }
    companion object {
        fun fromJson(o: JSONObject): FileItem = FileItem(
            id = o.intValue("id"), listingId = o.intValue("listing_id"), listingCode = o.text("listing_code"),
            listingTitle = o.text("listing_title"), direction = o.text("direction"), gpuModel = o.text("gpu_model"),
            filename = o.text("filename"), size = o.optLong("size", 0), mime = o.text("mime"),
            kind = o.text("kind", "document"), createdAt = o.text("created_at"),
            downloadUrl = o.text("download_url"), url = o.text("url"), canDownload = o.optBoolean("can_download", true),
        )
    }
}

data class PickedFile(val uri: android.net.Uri, val name: String, val size: Long)

// ---------------------------------------------------------------------------
// Labels and compact formatters shared by all screens
// ---------------------------------------------------------------------------
fun directionLabel(v: String): String = if (v == "buy") "采购" else "出售"
fun statusLabel(v: String): String = when (v) {
    "pending" -> "待确认"; "active" -> "有效"; "matching" -> "匹配中"; "locked" -> "已锁定"
    "closed" -> "已关闭"; "expired" -> "已过期"; else -> v
}
fun rebateLabel(v: String): String = when (v) {
    "buy" -> "买返"; "sell" -> "卖返"; "none" -> "无居间费"; else -> "居间费待确认"
}
fun rebatePayerLabel(v: String): String = when (v) {
    "buy" -> "买方承担"; "sell" -> "卖方承担"; else -> "待确认"
}
fun priceBasisLabel(v: String): String = when (v) { "total" -> "总价"; "unit" -> "单台价"; else -> "待确认" }
fun locationTypeLabel(v: String): String = when (v) { "domestic" -> "国内"; "overseas" -> "海外"; else -> "交易地待确认" }
fun tradeDateShort(iso: String): String {
    val p = iso.split("-")
    if (p.size != 3) return iso
    val month = p[1].toIntOrNull() ?: return iso
    val day = p[2].toIntOrNull() ?: return iso
    return "${month}月${day}日"
}
fun tradeDateYear(iso: String): String = iso.substringBefore("-")
fun tradeDateWeekday(iso: String): String = try {
    when (java.time.LocalDate.parse(iso).dayOfWeek.value) {
        1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"; 5 -> "周五"; 6 -> "周六"; else -> "周日"
    }
} catch (_: Exception) { "" }
fun isValidTradeDate(iso: String): Boolean = try { java.time.LocalDate.parse(iso); true } catch (_: Exception) { false }
fun normalizeTradeDateInput(raw: String): String? {
    val s = raw.trim()
    val m = Regex("^(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})$").matchEntire(s) ?: return null
    val iso = "${m.groupValues[1]}-${m.groupValues[2].padStart(2, '0')}-${m.groupValues[3].padStart(2, '0')}"
    return if (isValidTradeDate(iso)) iso else null
}
fun roleLabel(v: String): String = mapOf("superadmin" to "超级管理员", "admin" to "管理员", "manager" to "主管", "sales" to "业务员", "finance" to "财务").getOrDefault(v, v)

fun formatNumber(v: Double): String {
    val rounded = kotlin.math.round(v)
    if (kotlin.math.abs(v - rounded) < 1e-9) return rounded.toLong().toString()
    return java.math.BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
}
fun formatEditable(v: Double): String = if (v == 0.0) "0" else formatNumber(v)
fun formatAmountParts(v: Double): Pair<String, String> {
    val a = kotlin.math.abs(v)
    return when {
        a >= 100_000_000 -> Pair(DecimalFormat("#.######").format(v / 100_000_000), "亿")
        a >= 10_000 -> Pair(DecimalFormat("#.##").format(v / 10_000), "万")
        else -> Pair(DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US)).format(v), "")
    }
}
fun formatAmount(v: Double): String = formatAmountParts(v).let { it.first + it.second }
fun moneyText(list: List<Money>): String =
    if (list.isEmpty()) "—" else list.joinToString(" + ") { "${it.currency} ${formatAmount(it.amount)}" }
fun sumMoneyParts(vararg groups: List<Money>): List<Money> {
    val totals = LinkedHashMap<String, Double>()
    for (group in groups) for (m in group) {
        val cur = m.currency.trim().uppercase()
        if (cur.isBlank() || m.amount == 0.0) continue
        totals[cur] = (totals[cur] ?: 0.0) + m.amount
    }
    return totals.map { Money(currency = it.key, amount = Math.round(it.value * 100.0) / 100.0) }
}
fun compactCommission(list: List<Money>): String =
    if (list.isEmpty()) "—" else list.joinToString(" + ") { "${it.currency} ${formatAmount(it.amount)}" }
fun formatSize(n: Long): String = when {
    n >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", n / 1024.0 / 1024.0)
    n >= 1024 -> String.format(Locale.US, "%.0f KB", n / 1024.0)
    else -> "$n B"
}
fun shortTime(s: String): String = if (s.length >= 16) s.substring(5, 16) else s
fun safeFileName(s: String): String = s.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").take(140).ifBlank { "bidmart-file" }
