package br.com.finsavior.monolith.finsavior_monolith.config.ai

import br.com.finsavior.monolith.finsavior_monolith.config.ai.OpenAiModelConfig
import br.com.finsavior.monolith.finsavior_monolith.model.dto.BillTableDataDTO
import br.com.finsavior.monolith.finsavior_monolith.model.dto.CardDTO
import br.com.finsavior.monolith.finsavior_monolith.model.dto.ChatMessageDTO
import br.com.finsavior.monolith.finsavior_monolith.model.dto.GoalDTO
import br.com.finsavior.monolith.finsavior_monolith.model.dto.FixedBillDTO
import br.com.finsavior.monolith.finsavior_monolith.model.dto.ProfileDataDTO
import br.com.finsavior.monolith.finsavior_monolith.model.enums.PlanTypeEnum
import br.com.finsavior.monolith.finsavior_monolith.model.enums.BillTypeEnum
import br.com.finsavior.monolith.finsavior_monolith.service.AiChatService
import br.com.finsavior.monolith.finsavior_monolith.service.BillService
import br.com.finsavior.monolith.finsavior_monolith.service.CardService
import br.com.finsavior.monolith.finsavior_monolith.service.GoalService
import br.com.finsavior.monolith.finsavior_monolith.service.FixedBillService
import br.com.finsavior.monolith.finsavior_monolith.service.TermsAndPrivacyService
import br.com.finsavior.monolith.finsavior_monolith.service.UserService
import dev.langchain4j.agent.tool.P
import dev.langchain4j.agent.tool.Tool
import jakarta.annotation.PostConstruct
import mu.KLogger
import mu.KotlinLogging
import org.springframework.context.annotation.Lazy
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.math.BigDecimal
import java.math.RoundingMode

data class BillToolResult(
    val items: List<BillTableDataDTO>,
    val totalCount: Int,
    val truncated: Boolean
)

data class FixedBillToolResult(
    val items: List<FixedBillDTO>,
    val totalCount: Int,
    val truncated: Boolean
)

data class FixedCostSimulation(
    val billDate: String,
    val fixedCosts: BigDecimal,
    val excludedCosts: BigDecimal,
    val simulatedCosts: BigDecimal,
    val income: BigDecimal,
    val percentage: BigDecimal?,
    val fixedBillCount: Int,
    val includedItems: List<BillTableDataDTO>,
    val itemsTruncated: Boolean
)

@Service
class MCPToolsConfig(
    private val jdbcTemplate: JdbcTemplate,
    private val userService: UserService,
    @param:Lazy
    private val aiChatService: AiChatService,
    private val billService: BillService,
    private val cardService: CardService,
    private val goalService: GoalService,
    private val termsAndPrivacyService: TermsAndPrivacyService,
    private val fixedBillService: FixedBillService
) {

    private val log: KLogger = KotlinLogging.logger {  }

    private fun cappedBills(bills: List<BillTableDataDTO>): BillToolResult =
        BillToolResult(
            items = bills.take(OpenAiModelConfig.MCP_MAX_BILL_ROWS),
            totalCount = bills.size,
            truncated = bills.size > OpenAiModelConfig.MCP_MAX_BILL_ROWS
        )

    private fun truncateChat(text: String): String {
        val max = OpenAiModelConfig.MCP_MAX_CHAT_MESSAGE_CHARS
        return if (text.length <= max) text else text.take(max - 1) + "…"
    }

    @PostConstruct
    fun verifyBeanCreation() {
        log.info(">>> MCPToolsConfig BEAN CRIADO com sucesso! <<<")
    }

    @Tool(value = ["Get user profile data (fisrtName, lastName, name, email, plan, id and username)"])
    fun getProfileData(): ProfileDataDTO =
        userService.getProfileData()

    @Tool(value = ["Load expense table data for a given month"])
    fun loadMainTableData(
        @P("Parameter billDate in 'Mmm yyyy' format (e.g. 'May 2025')") billDate: String
    ): BillToolResult =
        cappedBills(billService.loadMainTableData(billDate))

    @Tool(value = ["Load card IDs and names for the authenticated user"])
    fun loadUserCards(): List<CardDTO> =
        cardService.listUserCards()

    @Tool(value = ["List the authenticated user's active recurring bill templates, including card, amount and generation strategy. This list is not limited to a billing month."])
    fun loadFixedBills(): FixedBillToolResult {
        val bills = fixedBillService.listFixedBills().filter { it.active }
        return FixedBillToolResult(
            bills.take(OpenAiModelConfig.MCP_MAX_BILL_ROWS),
            bills.size,
            bills.size > OpenAiModelConfig.MCP_MAX_BILL_ROWS
        )
    }

    @Tool(value = ["Load credit‐card expenses for a given month"])
    fun loadCardTableData(
        @P("Parameter billDate in 'Mmm yyyy' format (e.g. 'May 2025')") billDate: String
    ): BillToolResult =
        cappedBills(billService.loadCardTableData(billDate))

    @Tool(value = ["Load credit‐card expenses for a given month by cardId"])
    fun loadCardExpensesByCardId(
        @P("Parameter billDate in 'Mmm yyyy' format (e.g. 'May 2025')") billDate: String,
        @P("The ID of the credit card") cardId: Long
    ): BillToolResult =
        cappedBills(billService.loadCardExpenses(billDate, cardId))

    @Tool(value = ["Load assets (salary, bonuses, etc) for a given month"])
    fun loadAssetsTableData(
        @P("Parameter billDate in 'Mmm yyyy' format (e.g. 'May 2025')") billDate: String
    ): BillToolResult =
        cappedBills(billService.loadAssetsTableData(billDate))

    @Tool(value = ["Load credit‐card payments (invoice payments) for a given month"])
    fun loadPaymentCardTableData(
        @P("Parameter billDate in 'Mmm yyyy' format (e.g. 'May 2025')") billDate: String
    ): BillToolResult =
        cappedBills(billService.loadPaymentCardTableData(billDate))

    @Tool(value = ["Calculate exact monthly recurring and installment expenses across main and credit card tables. Only records marked recurring or installment are included; card invoice payments are excluded. Exclude only IDs explicitly selected by the user. Income must be explicitly confirmed by the user."])
    fun simulateFixedCosts(
        @P("Billing month in 'Mmm yyyy' format") billDate: String,
        @P("IDs of fixed or installment expenses the user explicitly wants excluded; empty list if none") excludedIds: List<Long>,
        @P("Confirmed monthly income; use zero when unknown") income: BigDecimal
    ): FixedCostSimulation {
        require(income >= BigDecimal.ZERO) { "Income cannot be negative" }
        val fixed = (billService.loadMainTableData(billDate) + billService.loadCardTableData(billDate))
            .filter { it.billType == BillTypeEnum.EXPENSE && (it.isRecurrent == true || it.fixedBillId != null || it.isInstallment == true) }
        val ids = excludedIds.toSet()
        require(ids.all { id -> fixed.any { it.id == id } }) { "Excluded IDs must identify fixed or installment expenses in this month" }
        val total = fixed.sumOf { it.billValue }
        val excluded = fixed.filter { it.id in ids }.sumOf { it.billValue }
        val remaining = total - excluded
        val included = fixed.filterNot { it.id in ids }.sortedByDescending { it.billValue }
        return FixedCostSimulation(
            billDate, total, excluded, remaining, income,
            if (income > BigDecimal.ZERO) remaining.multiply(BigDecimal(100)).divide(income, 2, RoundingMode.HALF_UP) else null,
            fixed.size, included.take(OpenAiModelConfig.MCP_MAX_BILL_ROWS),
            included.size > OpenAiModelConfig.MCP_MAX_BILL_ROWS
        )
    }

    @Tool(value = ["Delete a bill item by its ID"])
    fun deleteBillItem(@P("itemId from bill_table_data") itemId: Long): String {
        billService.deleteItemFromTable(itemId)
        return "OK"
    }

    @Tool(value = [
        "Deletes a bill, expense, or financial record by its unique ID.",
        "If the bill is part of an installment plan, you can choose to delete all related installments.",
        "To delete all installments, ask the user for confirmation and set 'deleteAll' to true."
    ])
    fun deleteBill(
        @P(value =
            "The unique identifier (ID) of the bill to be deleted. " +
            "If the bill is part of an installment, " +
            "this ID can be from any of the installments in the group."
        )
        itemId: Long,
        @P(value =
            "Set to 'true' to delete all bills in the installment group." +
            "Set to 'false' to delete only the specified bill." +
            "Always confirm with the user before setting this to 'true'."
        )
        deleteAll: Boolean
    ): String {
        billService.deleteItem(itemId, deleteAll)
        return "OK"
    }

    @Tool(value = ["Edit a bill item. ID is mandatory."])
    fun editBillItem(
        @P("request containing the data to update the register in bill_table_data") request: BillTableDataDTO
    ): String {
        billService.billUpdate(request)
        return "OK"
    }

    @Tool(value = ["Fetch user chat history (offset, limit)"])
    fun getChatHistory(
        @P("offset") offset: Int,
        @P("limit") limit: Int
    ): List<ChatMessageDTO> {
        val userId = userService.getUserByContext().id!!
        val safeLimit = minOf(limit, OpenAiModelConfig.MCP_MAX_CHAT_HISTORY_ROWS)
        return aiChatService.getUserChatHistoryDTO(userId, offset, safeLimit).map {
            ChatMessageDTO(
                userMessage = truncateChat(it.userMessage),
                assistantResponse = truncateChat(it.assistantResponse),
                createdAt = it.createdAt
            )
        }
    }

    @Tool(value = ["Load the authenticated user's current financial goals (name, target, progress, deadline, category)"])
    fun loadUserGoals(): List<GoalDTO> =
        goalService.getGoals()

    @Tool(value = ["Get official app information and features"])
    fun getAppInfo(): Map<String, Any> = mapOf(
        "description" to """
            O FinSavior é um app de **gerenciamento financeiro pessoal com inteligência artificial**. 
            Ele foi criado para simplificar o controle de gastos, receitas, metas e decisões financeiras, 
            com ajuda da IA (você! 👋).
        """.trimIndent(),
        "features" to listOf(
            "Assistente inteligente (Savi)",
            "Análises automáticas",
            "Controle de gastos e receitas",
            "Relatórios personalizados"
        ),
        "more_info" to "Acesse Menu > Sobre o FinSavior"
    )

    @Tool(value = ["Get developer information"])
    fun getDevInfo(): Map<String, String> = mapOf(
        "creator" to "Hachibitz - Felipe Almeida (Desenvolvedor Solo)",
        "story" to """
            O app nasceu de um dev solo (apelido: **Hachibitz**) que começou tudo com... uma planilha do Excel 😅. 
            Ele sentiu que precisava de algo mais poderoso pra gerenciar suas finanças, e foi aí que o FinSavior nasceu — 
            com muito carinho e café. ☕
            
            Ele cuidou de tudo: front, back, design, testes, segurança... tudo mesmo! Com a chegada da IA, ele viu a chance 
            de transformar o app em algo mais potente e útil pra todo mundo. E decidiu: *“Por que não ajudar outras pessoas também?”*
        """.trimIndent(),
        "contact" to "https://www.linkedin.com/in/felipe-almeida-dev/",
        "more_info" to "Acesse Menu > Sobre o dev"
    )

    @Tool(value = ["Get current plan features and limits"])
    fun getPlanDetails(@P("planType from user profile") planType: String): Map<String, Any> {
        val plan = PlanTypeEnum.valueOf(planType)
        return mapOf(
            "name" to plan.name,
            "features" to listOf(
                "${plan.amountOfMonthAnalysisPerMonth} análises mensais",
                "${plan.amountOfTrimesterAnalysisPerMonth} análises trimestrais",
                "${plan.amountOfAnnualAnalysisPerMonth} análises anuais",
                "${plan.amountOfChatMessagesWithSavi} mensagens com a Savi por mês",
                "Até ${if (plan.maxTokensPerMonth == Int.MAX_VALUE) "ilimitados" else plan.maxTokensPerMonth} tokens de IA por mês",
                "Até ${plan.maxAudioMinutesPerMonth} minutos de áudio por mês",
                "Modelo Savi: ${if (plan.usesAdvancedChatModel()) "Luna (Plus/Premium)" else "4.1 mini"}"
            ),
            "limits" to mapOf(
                "mensagens" to plan.amountOfChatMessagesWithSavi,
                "tokens" to if (plan.maxTokensPerMonth == Int.MAX_VALUE) "ilimitados" else plan.maxTokensPerMonth,
                "audioMinutes" to plan.maxAudioMinutesPerMonth
            )
        )
    }

    @Tool("Get the current date and time")
    fun getCurrentDateTime(): String {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
    }

    @Tool("Register a new bill or expense manually")
    fun addBillItem(
        @P("Data for the new bill. Don't provide ID. The field 'billDate' MUST " +
                "have the following format: 'Mon YYYY' e.g. May 2025") request: BillTableDataDTO
    ): String {
        billService.billRegister(request)
        return "Conta registrada com sucesso."
    }

    @Tool(value = ["Get terms of service"])
    fun getTerms(): String = termsAndPrivacyService.getTerms()

    @Tool(value = ["Get privacy policy"])
    fun getPrivacyPolicy(): String = termsAndPrivacyService.getPrivacyPolicy()
}