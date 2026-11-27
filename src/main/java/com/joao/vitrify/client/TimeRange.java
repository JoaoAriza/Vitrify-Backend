package com.joao.vitrify.client;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Um intervalo de funcionamento ("08:00"–"12:00"). Um dia pode ter vários (pausa para
 * almoço). close &lt; open = vira a meia-noite (bar até 02:00); open == close é recusado.
 */
public record TimeRange(
        @NotNull(message = "Informe o horário.") @Pattern(regexp = HH_MM, message = "Use HH:mm.") String open,
        @NotNull(message = "Informe o horário.") @Pattern(regexp = HH_MM, message = "Use HH:mm.") String close) {

    public static final String HH_MM = "^([01]\\d|2[0-3]):[0-5]\\d$";
}
