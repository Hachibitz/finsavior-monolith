package br.com.finsavior.monolith.finsavior_monolith.repository

import br.com.finsavior.monolith.finsavior_monolith.model.entity.FixedBill
import br.com.finsavior.monolith.finsavior_monolith.model.enums.FixedBillGenerationStrategyEnum
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Repository
interface FixedBillRepository : JpaRepository<FixedBill, Long> {
    fun findAllByUserId(userId: Long): List<FixedBill>
    fun deleteByUserId(userId: Long)

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FixedBill f where f.active = true and f.generationStrategy = :strategy order by f.id")
    fun lockAllActiveByStrategy(@Param("strategy") strategy: FixedBillGenerationStrategyEnum): List<FixedBill>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FixedBill f where f.user.id = :userId and f.active = true and f.generationStrategy = :strategy order by f.id")
    fun lockActiveForUserByStrategy(
        @Param("userId") userId: Long,
        @Param("strategy") strategy: FixedBillGenerationStrategyEnum
    ): List<FixedBill>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FixedBill f where f.id = :id")
    fun lockById(@Param("id") id: Long): FixedBill?
}
