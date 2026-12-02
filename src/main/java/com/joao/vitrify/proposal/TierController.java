package com.joao.vitrify.proposal;

import java.util.Arrays;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/tiers — os 5 níveis: nome, o que inclui e quando oferecer (em português, para as telas)
 * GET /api/tier-prices — a tabela de preços dos países que têm preço
 * PUT /api/tier-prices/{país} {currency, prices} — troca a tabela de um país
 */
@RestController
class TierController {

    record TierResponse(int number, String name, List<String> items, String trigger, String infraCost) {

        static TierResponse of(Tier tier) {
            ProposalLabels labels = ProposalLabels.forLocale(ProposalLabels.OWNER_LOCALE);
            return new TierResponse(tier.number(), labels.name(tier), labels.items(tier), tier.trigger(),
                    tier.infraCost());
        }
    }

    private final PriceTable prices;

    TierController(PriceTable prices) {
        this.prices = prices;
    }

    @GetMapping("/api/tiers")
    List<TierResponse> tiers() {
        return Arrays.stream(Tier.values()).map(TierResponse::of).toList();
    }

    @GetMapping("/api/tier-prices")
    List<PriceTable.CountryPrices> prices() {
        return prices.all();
    }

    @PutMapping("/api/tier-prices/{countryCode}")
    PriceTable.CountryPrices save(@PathVariable String countryCode, @RequestBody PriceTable.PricesInput input) {
        return prices.save(countryCode, input);
    }
}
