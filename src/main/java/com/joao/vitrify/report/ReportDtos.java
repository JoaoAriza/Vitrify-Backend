package com.joao.vitrify.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** O que os relatórios devolvem (taxas em %, com 1 casa; null = sem base para calcular). */
public final class ReportDtos {

    private ReportDtos() {
    }

    /**
     * KPIs. sent/responded/accepted/closed/refused e as taxas são da coorte do primeiro contato
     * no período; searches/leadsFound/registered/showcasesGenerated são volumes do período.
     *
     * @param dealValue          criação vendida, por moeda: o último fechamento de cada nível de cada cliente
     * @param monthlyValue       mensalidade combinada hoje, por moeda (a do último fechamento que a informou)
     * @param avgHoursToResponse do primeiro contato até a primeira resposta
     * @param avgDaysToClose     do primeiro contato até o fechamento
     */
    public record Summary(
            long searches,
            long leadsFound,
            long registered,
            long showcasesGenerated,
            long sent,
            long responded,
            Double responseRate,
            long accepted,
            Double acceptRate,
            long closed,
            Double closeRate,
            long refused,
            List<Money> dealValue,
            List<Money> monthlyValue,
            Double avgHoursToResponse,
            Double avgDaysToClose) {
    }

    public record Money(String currency, BigDecimal total) {
    }

    public record FunnelStep(String key, String label, long count) {
    }

    public record DimensionRow(String key, long sent, long responded, long accepted, long closed, long refused,
                               Double responseRate, Double acceptRate, Double closeRate) {
    }

    public record Count(String key, long count) {
    }

    /** period = segunda-feira da semana ou dia 1 do mês. */
    public record TimePoint(LocalDate period, long sent, long accepted) {
    }

    /** key = "MON".."SUN" ou "00".."23". */
    public record TimingRow(String key, long sent, long responded, Double responseRate) {
    }

    public record SendTiming(List<TimingRow> byWeekday, List<TimingRow> byHour) {
    }

    public record UsageMonth(String month, String sku, long requests, int freeTier, double estimatedCostUsd) {
    }

    public record QueueDay(LocalDate date, long selected, long sent, long skipped, long postponed, int cap,
                           boolean brakeActive) {
    }

    /**
     * @param brakeDays             dias com o freio de qualidade ligado
     * @param avgMinutesReleaseToSend da liberação do item até o envio
     */
    public record QueueReport(LocalDate from, LocalDate to, List<QueueDay> days, long brakeDays,
                              Double avgMinutesReleaseToSend) {
    }
}
