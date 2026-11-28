package com.joao.vitrify.outreach.template;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MessageTemplateRepository extends JpaRepository<MessageTemplate, UUID> {

    Optional<MessageTemplate> findByLocaleAndPurposeAndIsDefaultTrue(String locale, TemplatePurpose purpose);

    List<MessageTemplate> findAllByOrderByLocaleAscPurposeAscNameAsc();

    /** Tira o "padrão" dos outros do mesmo idioma e finalidade (índice único parcial no banco). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update MessageTemplate t set t.isDefault = false
            where t.locale = :locale and t.purpose = :purpose and t.isDefault = true and t.id <> :keep""")
    int clearDefault(@Param("locale") String locale, @Param("purpose") TemplatePurpose purpose,
                     @Param("keep") UUID keep);
}
