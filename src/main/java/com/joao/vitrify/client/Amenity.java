package com.joao.vitrify.client;

/**
 * Comodidades do lugar — os itens da aba "Sobre" do Google Maps que a Places API entrega como
 * atributos (entrega, para viagem, acessibilidade, pagamento…). Vêm na importação e ficam
 * editáveis no cadastro; a vitrine mostra por grupo, no idioma do cliente
 * (showcase/i18n: amenity.CODIGO e amenityGroup.GRUPO).
 */
public enum Amenity {

    DINE_IN(Group.SERVICE),
    TAKEOUT(Group.SERVICE),
    DELIVERY(Group.SERVICE),
    CURBSIDE_PICKUP(Group.SERVICE),
    RESERVATIONS(Group.SERVICE),

    BREAKFAST(Group.MENU),
    BRUNCH(Group.MENU),
    LUNCH(Group.MENU),
    DINNER(Group.MENU),
    COFFEE(Group.MENU),
    DESSERT(Group.MENU),
    VEGETARIAN(Group.MENU),
    BEER(Group.MENU),
    WINE(Group.MENU),
    COCKTAILS(Group.MENU),
    KIDS_MENU(Group.MENU),

    OUTDOOR_SEATING(Group.PLACE),
    LIVE_MUSIC(Group.PLACE),
    GOOD_FOR_CHILDREN(Group.PLACE),
    GOOD_FOR_GROUPS(Group.PLACE),
    PETS_ALLOWED(Group.PLACE),
    RESTROOM(Group.PLACE),

    WHEELCHAIR_ENTRANCE(Group.ACCESSIBILITY),
    WHEELCHAIR_PARKING(Group.ACCESSIBILITY),
    WHEELCHAIR_RESTROOM(Group.ACCESSIBILITY),
    WHEELCHAIR_SEATING(Group.ACCESSIBILITY),

    CREDIT_CARD(Group.PAYMENT),
    DEBIT_CARD(Group.PAYMENT),
    NFC(Group.PAYMENT),
    CASH_ONLY(Group.PAYMENT),

    FREE_PARKING(Group.PARKING),
    PAID_PARKING(Group.PARKING),
    STREET_PARKING(Group.PARKING),
    VALET_PARKING(Group.PARKING);

    /** A ordem dos grupos é a ordem na vitrine. */
    public enum Group {
        SERVICE, MENU, PLACE, ACCESSIBILITY, PAYMENT, PARKING
    }

    private final Group group;

    Amenity(Group group) {
        this.group = group;
    }

    public Group group() {
        return group;
    }
}
