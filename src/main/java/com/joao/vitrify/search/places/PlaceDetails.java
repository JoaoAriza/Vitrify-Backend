package com.joao.vitrify.search.places;

import com.joao.vitrify.client.Amenity;
import java.util.ArrayList;
import java.util.List;

/**
 * Place Details (New) com os atributos da aba "Sobre" do Maps (SKU Place Details Enterprise +
 * Atmosphere) e a nota. Só o que vem true vira comodidade; ausente = o Google não sabe.
 */
public record PlaceDetails(
        Double rating,
        Integer userRatingCount,
        String googleMapsUri,
        String websiteUri,
        PlacesResponse.OpeningHours regularOpeningHours,
        Boolean dineIn,
        Boolean takeout,
        Boolean delivery,
        Boolean curbsidePickup,
        Boolean reservable,
        Boolean servesBreakfast,
        Boolean servesBrunch,
        Boolean servesLunch,
        Boolean servesDinner,
        Boolean servesCoffee,
        Boolean servesDessert,
        Boolean servesVegetarianFood,
        Boolean servesBeer,
        Boolean servesWine,
        Boolean servesCocktails,
        Boolean menuForChildren,
        Boolean outdoorSeating,
        Boolean liveMusic,
        Boolean goodForChildren,
        Boolean goodForGroups,
        Boolean allowsDogs,
        Boolean restroom,
        Accessibility accessibilityOptions,
        Payment paymentOptions,
        Parking parkingOptions,
        Boolean pureServiceAreaBusiness) {

    /**
     * O field mask da consulta: exatamente os campos acima (nomes conferidos no discovery do Places).
     * pureServiceAreaBusiness é da faixa Pro, como accessibilityOptions, que já vinha: não muda o preço.
     * websiteUri e regularOpeningHours são da faixa Enterprise, como rating: também não.
     */
    public static final String FIELD_MASK = "id,rating,userRatingCount,googleMapsUri,websiteUri,regularOpeningHours,"
            + "dineIn,takeout,delivery,curbsidePickup,reservable,"
            + "servesBreakfast,servesBrunch,servesLunch,servesDinner,servesCoffee,servesDessert,"
            + "servesVegetarianFood,servesBeer,servesWine,servesCocktails,menuForChildren,"
            + "outdoorSeating,liveMusic,goodForChildren,goodForGroups,allowsDogs,restroom,"
            + "accessibilityOptions,paymentOptions,parkingOptions,pureServiceAreaBusiness";

    public record Accessibility(Boolean wheelchairAccessibleEntrance, Boolean wheelchairAccessibleParking,
                                Boolean wheelchairAccessibleRestroom, Boolean wheelchairAccessibleSeating) {
    }

    public record Payment(Boolean acceptsCreditCards, Boolean acceptsDebitCards, Boolean acceptsCashOnly,
                          Boolean acceptsNfc) {
    }

    public record Parking(Boolean freeParkingLot, Boolean paidParkingLot, Boolean freeStreetParking,
                          Boolean paidStreetParking, Boolean valetParking, Boolean freeGarageParking,
                          Boolean paidGarageParking) {
    }

    /** As comodidades, na ordem do enum (= a ordem na vitrine). */
    public List<Amenity> amenities() {
        List<Amenity> found = new ArrayList<>();
        add(found, dineIn, Amenity.DINE_IN);
        add(found, takeout, Amenity.TAKEOUT);
        add(found, delivery, Amenity.DELIVERY);
        add(found, curbsidePickup, Amenity.CURBSIDE_PICKUP);
        add(found, reservable, Amenity.RESERVATIONS);
        add(found, servesBreakfast, Amenity.BREAKFAST);
        add(found, servesBrunch, Amenity.BRUNCH);
        add(found, servesLunch, Amenity.LUNCH);
        add(found, servesDinner, Amenity.DINNER);
        add(found, servesCoffee, Amenity.COFFEE);
        add(found, servesDessert, Amenity.DESSERT);
        add(found, servesVegetarianFood, Amenity.VEGETARIAN);
        add(found, servesBeer, Amenity.BEER);
        add(found, servesWine, Amenity.WINE);
        add(found, servesCocktails, Amenity.COCKTAILS);
        add(found, menuForChildren, Amenity.KIDS_MENU);
        add(found, outdoorSeating, Amenity.OUTDOOR_SEATING);
        add(found, liveMusic, Amenity.LIVE_MUSIC);
        add(found, goodForChildren, Amenity.GOOD_FOR_CHILDREN);
        add(found, goodForGroups, Amenity.GOOD_FOR_GROUPS);
        add(found, allowsDogs, Amenity.PETS_ALLOWED);
        add(found, restroom, Amenity.RESTROOM);
        if (accessibilityOptions != null) {
            add(found, accessibilityOptions.wheelchairAccessibleEntrance(), Amenity.WHEELCHAIR_ENTRANCE);
            add(found, accessibilityOptions.wheelchairAccessibleParking(), Amenity.WHEELCHAIR_PARKING);
            add(found, accessibilityOptions.wheelchairAccessibleRestroom(), Amenity.WHEELCHAIR_RESTROOM);
            add(found, accessibilityOptions.wheelchairAccessibleSeating(), Amenity.WHEELCHAIR_SEATING);
        }
        if (paymentOptions != null) {
            add(found, paymentOptions.acceptsCreditCards(), Amenity.CREDIT_CARD);
            add(found, paymentOptions.acceptsDebitCards(), Amenity.DEBIT_CARD);
            add(found, paymentOptions.acceptsNfc(), Amenity.NFC);
            add(found, paymentOptions.acceptsCashOnly(), Amenity.CASH_ONLY);
        }
        if (parkingOptions != null) {
            add(found, any(parkingOptions.freeParkingLot(), parkingOptions.freeGarageParking()), Amenity.FREE_PARKING);
            add(found, any(parkingOptions.paidParkingLot(), parkingOptions.paidGarageParking()), Amenity.PAID_PARKING);
            add(found, any(parkingOptions.freeStreetParking(), parkingOptions.paidStreetParking()), Amenity.STREET_PARKING);
            add(found, parkingOptions.valetParking(), Amenity.VALET_PARKING);
        }
        return found.stream().sorted().toList();
    }

    private static void add(List<Amenity> found, Boolean value, Amenity amenity) {
        if (Boolean.TRUE.equals(value)) {
            found.add(amenity);
        }
    }

    private static Boolean any(Boolean a, Boolean b) {
        return Boolean.TRUE.equals(a) || Boolean.TRUE.equals(b);
    }
}
