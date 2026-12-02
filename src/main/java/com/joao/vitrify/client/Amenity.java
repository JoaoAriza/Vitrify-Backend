package com.joao.vitrify.client;

import com.joao.vitrify.showcase.render.CategoryIcon;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Comodidades do lugar. As da aba "Sobre" do Google Maps (entrega, cardápio, acessibilidade,
 * pagamento…) vêm na importação; as outras (provador, hora marcada…) o Google não informa e
 * são marcadas no cadastro. Cada uma vale para alguns tipos de negócio ({@link Family});
 * sem tipo = vale para todos. A vitrine mostra por grupo, no idioma do cliente
 * (showcase/i18n: amenity.CODIGO e amenityGroup.GRUPO).
 *
 * <p>A ordem das constantes é a ordem na tela e na vitrine (o banco guarda pelo nome).
 */
public enum Amenity {

    // ── Opções de serviço ──
    DINE_IN(Group.SERVICE, Family.FOOD),
    TAKEOUT(Group.SERVICE, Family.FOOD),
    DELIVERY(Group.SERVICE, Family.FOOD, Family.RETAIL, Family.PET, Family.OTHER),
    CURBSIDE_PICKUP(Group.SERVICE, Family.FOOD, Family.RETAIL),
    RESERVATIONS(Group.SERVICE, Family.FOOD),
    IN_STORE_PICKUP(Group.SERVICE, Family.RETAIL, Family.OTHER),
    ONLINE_SALES(Group.SERVICE, Family.RETAIL, Family.OTHER),
    EXCHANGES(Group.SERVICE, Family.RETAIL),
    APPOINTMENTS(Group.SERVICE, Family.BEAUTY, Family.HEALTH, Family.PET, Family.AUTO, Family.OFFICE,
            Family.HOME_SERVICES, Family.FITNESS, Family.OTHER),
    WALK_INS(Group.SERVICE, Family.BEAUTY, Family.PET, Family.AUTO),
    HOME_SERVICE(Group.SERVICE, Family.BEAUTY, Family.PET, Family.HEALTH, Family.HOME_SERVICES),
    ONLINE_SERVICE(Group.SERVICE, Family.OFFICE, Family.HEALTH, Family.FITNESS),
    EMERGENCY(Group.SERVICE, Family.HEALTH, Family.PET, Family.AUTO, Family.HOME_SERVICES),
    PICKUP_AND_DELIVERY(Group.SERVICE, Family.AUTO, Family.PET),
    FREE_ESTIMATE(Group.SERVICE, Family.AUTO, Family.HOME_SERVICES, Family.OFFICE),
    WARRANTY(Group.SERVICE, Family.AUTO, Family.HOME_SERVICES),
    TRIAL_CLASS(Group.SERVICE, Family.FITNESS),
    PERSONAL_TRAINER(Group.SERVICE, Family.FITNESS),
    GROUP_CLASSES(Group.SERVICE, Family.FITNESS),

    // ── No cardápio (comida) ──
    BREAKFAST(Group.MENU, Family.FOOD),
    BRUNCH(Group.MENU, Family.FOOD),
    LUNCH(Group.MENU, Family.FOOD),
    DINNER(Group.MENU, Family.FOOD),
    COFFEE(Group.MENU, Family.FOOD),
    DESSERT(Group.MENU, Family.FOOD),
    VEGETARIAN(Group.MENU, Family.FOOD),
    BEER(Group.MENU, Family.FOOD),
    WINE(Group.MENU, Family.FOOD),
    COCKTAILS(Group.MENU, Family.FOOD),
    KIDS_MENU(Group.MENU, Family.FOOD),

    // ── Ambiente ──
    OUTDOOR_SEATING(Group.PLACE, Family.FOOD),
    LIVE_MUSIC(Group.PLACE, Family.FOOD),
    GOOD_FOR_CHILDREN(Group.PLACE, Family.FOOD),
    GOOD_FOR_GROUPS(Group.PLACE, Family.FOOD),
    KIDS_AREA(Group.PLACE, Family.FOOD, Family.RETAIL),
    PETS_ALLOWED(Group.PLACE, Family.FOOD, Family.RETAIL, Family.OTHER),
    FITTING_ROOM(Group.PLACE, Family.RETAIL),
    WAITING_ROOM(Group.PLACE, Family.BEAUTY, Family.HEALTH, Family.PET, Family.AUTO, Family.OFFICE),
    LOCKER_ROOM(Group.PLACE, Family.FITNESS),
    RESTROOM(Group.PLACE),
    WIFI(Group.PLACE),
    AIR_CONDITIONING(Group.PLACE),

    // ── Acessibilidade (todos) ──
    WHEELCHAIR_ENTRANCE(Group.ACCESSIBILITY),
    WHEELCHAIR_PARKING(Group.ACCESSIBILITY),
    WHEELCHAIR_RESTROOM(Group.ACCESSIBILITY),
    WHEELCHAIR_SEATING(Group.ACCESSIBILITY),

    // ── Pagamento ──
    CREDIT_CARD(Group.PAYMENT),
    DEBIT_CARD(Group.PAYMENT),
    NFC(Group.PAYMENT),
    PIX(Group.PAYMENT),
    INSTALLMENTS(Group.PAYMENT, Family.RETAIL, Family.BEAUTY, Family.HEALTH, Family.PET, Family.AUTO,
            Family.OFFICE, Family.FITNESS, Family.HOME_SERVICES, Family.OTHER),
    HEALTH_PLANS(Group.PAYMENT, Family.HEALTH),
    CASH_ONLY(Group.PAYMENT),

    // ── Estacionamento (todos) ──
    FREE_PARKING(Group.PARKING),
    PAID_PARKING(Group.PARKING),
    STREET_PARKING(Group.PARKING),
    VALET_PARKING(Group.PARKING);

    /** A ordem dos grupos é a ordem na vitrine. */
    public enum Group {
        SERVICE, MENU, PLACE, ACCESSIBILITY, PAYMENT, PARKING
    }

    /** Tipo de negócio, pela categoria (o mesmo classificador do ícone da vitrine). */
    public enum Family {
        FOOD, RETAIL, BEAUTY, HEALTH, FITNESS, PET, AUTO, OFFICE, HOME_SERVICES, OTHER;

        public static Family of(String category) {
            return CategoryIcon.forCategory(category).family();
        }
    }

    private final Group group;
    /** Vazio = vale para todos os tipos de negócio. */
    private final Set<Family> families;

    Amenity(Group group, Family... families) {
        this.group = group;
        this.families = families.length == 0 ? EnumSet.allOf(Family.class) : EnumSet.copyOf(List.of(families));
    }

    public Group group() {
        return group;
    }

    public boolean appliesTo(Family family) {
        return families.contains(family);
    }

    /** As que valem para o tipo, na ordem da tela. */
    public static List<Amenity> forFamily(Family family) {
        return java.util.Arrays.stream(values()).filter(a -> a.appliesTo(family)).toList();
    }
}
