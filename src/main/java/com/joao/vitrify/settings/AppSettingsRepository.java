package com.joao.vitrify.settings;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface AppSettingsRepository extends JpaRepository<AppSettings, Short> {

    /**
     * SELECT … FOR UPDATE na linha única de configurações: serializa todo primeiro contato.
     * Duas abas (ou duas chamadas diretas à API) disputando a última vaga do dia: uma espera
     * a outra terminar e já enxerga o envio dela na contagem (HANDOFF §4.9).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AppSettings s where s.id = 1")
    Optional<AppSettings> lockSingleton();
}
