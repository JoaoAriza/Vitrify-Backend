package com.joao.vitrify.settings;

import org.springframework.data.jpa.repository.JpaRepository;

/** Linha única (id = 1). A trava do primeiro contato é a linha da fila do dia (QueueService). */
public interface AppSettingsRepository extends JpaRepository<AppSettings, Short> {
}
