package com.joao.vitrify.search.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.joao.vitrify.search.web.WebPresence.Bio;
import com.joao.vitrify.search.web.WebPresence.Business;
import com.joao.vitrify.search.web.WebPresence.Found;
import com.joao.vitrify.search.web.WebPresence.Link;
import com.joao.vitrify.search.web.WebPresence.Page;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Qual resultado da web é do negócio e qual só o lista. */
class WebPresenceTest {

    /** O caso real: o Google não tinha site, e ele tem site e Instagram. */
    private static final Business SAVE_H2O = new Business("Save H2O Mobile Car Dry Cleaning", "Lava-rápido",
            List.of("Dublin"), "County Dublin", "IE", "71234567");

    private static final String LONG = "Lorem ipsum dolor sit amet. ".repeat(30);

    private static Business business(String name, String city, String country, String phone) {
        return new Business(name, "Lava-rápido", List.of(city), null, country, phone);
    }

    private static Page page(String url, String title, String text) {
        return new Page(url, title, text);
    }

    private static Link site(Business business, String url, String title, String text) {
        return WebPresence.find(business, List.of(page(url, title, text))).website();
    }

    @Test
    void oCasoRealSiteEInstagramSaoDeleEOGuiaNao() {
        Found found = WebPresence.find(SAVE_H2O, List.of(
                page("https://www.locallyirish.ie/business/save-h2o-mobile-car-dry-cleaning/",
                        "Save H2O Mobile Car Dry Cleaning - Locally Irish",
                        "Save H2O, Dublin. Phone: 087 123 4567. Website: save-h2o.com"),
                page("https://www.save-h2o.com/services", "Waterless Car Cleaning | Save H2O",
                        "Mobile waterless car cleaning in Dublin. Call us on +353 87 123 4567. " + LONG),
                page("https://www.instagram.com/saveh2o.ie/", "Save H2O (@saveh2o.ie) • Instagram photos and videos",
                        "230 Followers. Waterless car cleaning, Dublin")));

        assertThat(found.website()).isEqualTo(new Link("https://www.save-h2o.com", true));
        assertThat(found.instagram()).isEqualTo(new Link("https://www.instagram.com/saveh2o.ie", true));
        assertThat(found.facebook()).isNull();
    }

    @Nested
    class Guias {

        /** Todos com o nome no título e o telefone na página: é o endereço que denuncia. */
        @ParameterizedTest
        @ValueSource(strings = {
                "https://www.locallyirish.ie/business/save-h2o/",
                "https://www.yelp.ie/biz/save-h2o-dublin",
                "https://www.goldenpages.ie/save-h2o-dublin/",
                "https://booksy.com/en-ie/12345_save-h2o_car-wash_dublin",
                "https://saveh2o.booksy.com/",
                "https://saveh2o.simplybook.me/v2/",
                "https://www.guia-que-ninguem-conhece.com/empresas/save-h2o",
                "https://carwash-finder.ie/dublin/save-h2o",
                "https://www.dublincarwash.ie/save-h2o",
                "https://saveh2o.guia-que-ninguem-conhece.com/",
                "https://maps.google.com/?cid=1001",
                "https://core.gov.ie/company/save-h2o",
                "https://linktr.ee/saveh2o",
                "https://www.tiktok.com/@saveh2o"})
        void paginaQueSoListaNuncaViraSite(String url) {
            assertThat(site(SAVE_H2O, url, "Save H2O Mobile Car Dry Cleaning, Dublin", "Dublin. Phone 087 123 4567"))
                    .isNull();
        }

        /** Um guia que por acaso tem uma das palavras do nome no endereço: no máximo, para conferir. */
        @Test
        void guiaComUmaPalavraDoNomeNoEnderecoNuncaTemCerteza() {
            Business business = business("Burke Murphy Valeting", "Dublin", "IE", "71234567");

            assertThat(site(business, "https://www.murphylocal.ie/listing/99", "Burke Murphy Valeting",
                    "Dublin 087 123 4567 " + LONG)).isEqualTo(new Link("https://www.murphylocal.ie", false));
        }

        @Test
        void dominioSoComPalavrasComunsNaoProvaNada() {
            assertThat(site(business("Tom's Barbers Dublin", "Dublin", "IE", "71234567"),
                    "https://dublinbarbers.ie/", "Barbers in Dublin", "Dublin 087 123 4567")).isNull();
        }

        /** Caso real: "carwash" junto é tão comum quanto "car wash". O 2º é um guia fora da lista. */
        @ParameterizedTest
        @ValueSource(strings = {"https://irishcarwash.ie/", "https://dublincarwash.ie/"})
        void oRamoEscritoJuntoTambemEPalavraComum(String url) {
            assertThat(site(business("Bedros V.I.P. Carwash", "Dublin", "IE", "52328555"), url,
                    "Find a Local Car Wash Near You", "Dublin 82, Cork 44. " + LONG)).isNull();
        }
    }

    @Nested
    class Site {

        @ParameterizedTest
        @CsvSource(delimiter = ';', quoteCharacter = '`', textBlock = """
                Barbearia do Zé              ; https://www.barbeariadoze.com.br/contato   ; https://www.barbeariadoze.com.br
                Müller Autowerkstatt GmbH    ; https://autowerkstatt-mueller.de/          ; https://autowerkstatt-mueller.de
                Müller Autowerkstatt GmbH    ; https://mullerautowerkstatt.de/            ; https://mullerautowerkstatt.de
                O'Brien's Car Wash           ; https://obrienscarwash.ie/                 ; https://obrienscarwash.ie
                The Shine Room Company Ltd   ; http://shineroom.co.uk/about               ; http://shineroom.co.uk
                Elite Shine | Best in Dublin ; https://eliteshine.ie                      ; https://eliteshine.ie
                Elite Shine - by John Burke  ; https://elite-shine.com/x/y?z=1            ; https://elite-shine.com
                J & B Cleaning               ; https://jbcleaning.ie/                     ; https://jbcleaning.ie
                J & B Cleaning               ; https://jandbcleaning.ie/                  ; https://jandbcleaning.ie
                Sabor & Cia (Shopping)       ; https://saborecia.com.br/sobre             ; https://saborecia.com.br
                Tantech Electricals          ; https://tantechelectrical.co.uk/           ; https://tantechelectrical.co.uk
                Car Wash Dublin              ; https://carwashdublin.ie/                  ; https://carwashdublin.ie
                Save H2O                     ; https://saveh2o.wixsite.com/my-site/about  ; https://saveh2o.wixsite.com/my-site
                Save H2O                     ; https://saveh2o.wordpress.com/2024/01/post ; https://saveh2o.wordpress.com
                Save H2O                     ; https://sites.google.com/view/save-h2o/faq ; https://sites.google.com/view/save-h2o
                Złota Myjnia                 ; https://zlotamyjnia.pl/                    ; https://zlotamyjnia.pl
                Café Bärtig                  ; https://www.xn--cafe-brtig-v5a.de/         ; https://www.xn--cafe-brtig-v5a.de
                """)
        void comONomeNoEnderecoEOTelefoneNaPaginaEDele(String name, String url, String expected) {
            Link link = site(business(name, "Dublin", "IE", "71234567"), url, "Home", "Tel. +353 (0)87 123-4567 " + LONG);

            assertThat(link).isEqualTo(new Link(expected, true));
        }

        @Test
        void nomeInteiroNoEnderecoECidadeNaPaginaBastam() {
            assertThat(site(business("Smyths Valeting", "Dublin", "IE", "71234567"), "https://smythsvaleting.com/",
                    "Valeting", "We come to you, all over Dublin. " + LONG))
                    .isEqualTo(new Link("https://smythsvaleting.com", true));
        }

        /**
         * Caso real (Varsóvia, teste da Exa): "Pogotowie Elektryczne" é só "eletricista de plantão", e o
         * site achado era de outro eletricista da cidade. Nome que é só a profissão: sem o telefone, conferir.
         */
        @ParameterizedTest
        @CsvSource(delimiter = ';', textBlock = """
                POGOTOWIE ELEKTRYCZNE           ; Eletricista         ; Warszawa  ; PL ; https://pogotowie-elektryczne-warszawa.pl/ ; 22018090
                Pomoc Hydrauliczna              ; Encanador           ; Warszawa  ; PL ; https://pomochydrauliczna.pl/              ; 22334455
                Urgencias Veterinarias 24 Horas ; Clínica veterinária ; Medellín  ; CO ; https://urgenciasveterinarias24horas.com/   ; 44445555
                Canalizadores Lisboa 24 Horas   ; Encanador           ; Lisboa    ; PT ; https://canalizadoreslisboa24horas.pt/     ; 21345678
                Asesoría Contable               ; Contabilidade       ; Monterrey ; MX ; https://asesoriacontable.mx/               ; 83456789
                """)
        void nomeQueESoAProfissaoPrecisaDoTelefone(String name, String category, String city, String country, String url,
                String phone) {
            Business business = new Business(name, category, List.of(city), null, country, phone);
            String home = url.replaceFirst("/$", "");

            assertThat(site(business, url, "Home", city + ". Tel. 500 600 700. " + LONG)).isEqualTo(new Link(home, false));
            assertThat(site(business, url, "Home", city + ". Tel. " + phone + ". " + LONG)).isEqualTo(new Link(home, true));
        }

        /** Caso real (Braga, teste da Exa): o nome no singular e o endereço no plural em "-es". */
        @Test
        void pluralEmEsDoPortuguesEDoEspanhol() {
            Business business = new Business("Reparação Esquentador Braga 24 Horas - Vulcano_Junkers SOS ESQUENTADORES",
                    "Encanador", List.of("Braga"), null, "PT", "53123456");
            String url = "https://reparacaoesquentadoresbraga.pt/";

            assertThat(site(business, url, "Esquentadores", "Braga. Tel. 253 123 456. " + LONG))
                    .isEqualTo(new Link("https://reparacaoesquentadoresbraga.pt", true));
            assertThat(site(business, url, "Esquentadores", "Braga. " + LONG))
                    .isEqualTo(new Link("https://reparacaoesquentadoresbraga.pt", false));
            assertThat(site(new Business("Gestor Ramírez", "Contabilidade", List.of("Santiago"), null, "CL", "26985042"),
                    "https://gestoresramirez.cl/", "Inicio", "Santiago. Tel. 2 2698 5042. " + LONG))
                    .isEqualTo(new Link("https://gestoresramirez.cl", true));
        }

        /** "Golden Lion" há em todo lugar: sem a cidade nem o telefone, é outro. */
        @Test
        void xaraDeOutraCidadeNaoEDele() {
            Business lion = business("Golden Lion", "Dublin", "IE", "71234567");

            assertThat(site(lion, "https://goldenlion.com/", "Golden Lion", "A pub in London. " + LONG)).isNull();
            // Com o domínio do país, ou sem texto para ler, fica para conferir.
            assertThat(site(lion, "https://goldenlion.ie/", "Golden Lion", "A pub in Cork. " + LONG))
                    .isEqualTo(new Link("https://goldenlion.ie", false));
            assertThat(site(lion, "https://goldenlion.com/", "Golden Lion", ""))
                    .isEqualTo(new Link("https://goldenlion.com", false));
        }

        @Test
        void umaPalavraSoPrecisaDoTelefoneParaTerCerteza() {
            Business smyths = business("Smyths", "Dublin", "IE", "71234567");

            assertThat(site(smyths, "https://smyths.ie/", "Smyths", "Dublin " + LONG))
                    .isEqualTo(new Link("https://smyths.ie", false));
            assertThat(site(smyths, "https://smyths.ie/", "Smyths", "Dublin, 087 1234567"))
                    .isEqualTo(new Link("https://smyths.ie", true));
            assertThat(site(smyths, "https://smyths.com/", "Smyths", "Toys in New York. " + LONG)).isNull();
        }

        /** O nome é o da rua: outro negócio da mesma rua também pode ter. Inteiro no endereço, é ele. */
        @Test
        void nomeDeRuaPrecisaDoNomeInteiroOuDoTelefone() {
            Business moss = business("Moss Lane Hand Car Wash", "Liverpool", "GB", "74598283");

            assertThat(site(moss, "https://mosslanegarage.co.uk/", "Moss Lane Garage", "Liverpool " + LONG))
                    .isEqualTo(new Link("https://mosslanegarage.co.uk", false));
            assertThat(site(moss, "https://mosslanehandcarwash.co.uk/", "Car wash", "Liverpool " + LONG))
                    .isEqualTo(new Link("https://mosslanehandcarwash.co.uk", true));
            assertThat(site(moss, "https://mosslane.co.uk/", "Car wash", "07474 598283 " + LONG))
                    .isEqualTo(new Link("https://mosslane.co.uk", true));
            // Sem a rua, nem o domínio do país vale: moss.co.uk é uma loja de ternos.
            assertThat(site(moss, "https://moss.co.uk/", "Moss", "Suits in London. " + LONG)).isNull();
        }

        /** "AB Motors" e "AB Garage" são dois negócios da mesma cidade. */
        @Test
        void nomeCurtoComOutroRamoNoEnderecoFicaParaConferir() {
            assertThat(site(business("AB Motors", "Dublin", "IE", "71234567"), "https://abgarage.ie/", "AB Garage",
                    "Garage in Dublin. 01 999 8888 " + LONG)).isEqualTo(new Link("https://abgarage.ie", false));
        }

        @Test
        void parteDoNomeComTelefoneSoTemCertezaNaPaginaInicial() {
            Business business = business("Burke Murphy Valeting", "Dublin", "IE", "71234567");

            assertThat(site(business, "https://burkevaleting.ie/", "Burke", "087 123 4567"))
                    .isEqualTo(new Link("https://burkevaleting.ie", true));
            assertThat(site(business, "https://burkevaleting.ie/a/b", "Burke", "087 123 4567"))
                    .isEqualTo(new Link("https://burkevaleting.ie", false));
            assertThat(site(business, "https://burkevaleting.ie/", "Burke", LONG)).isNull();
        }

        /** Domínio com as iniciais: só a página inicial, com o nome no título. */
        @Test
        void dominioSemONomeValeSeAPaginaInicialForDele() {
            Business business = business("John Burke Valeting", "Dublin", "IE", "71234567");

            assertThat(site(business, "https://jbv.ie/", "John Burke Valeting", "Dublin 087 123 4567"))
                    .isEqualTo(new Link("https://jbv.ie", true));
            assertThat(site(business, "https://jbv.ie/en", "John Burke Valeting", "All over Dublin"))
                    .isEqualTo(new Link("https://jbv.ie", false));
            assertThat(site(business, "https://jbv.ie/john-burke", "John Burke Valeting", "Dublin 087 123 4567")).isNull();
            assertThat(site(business, "https://jbv.ie/", "Car valeting", "Dublin 087 123 4567")).isNull();
        }

        @Test
        void enderecoComOutraPalavraNoMeioNaoEDele() {
            assertThat(site(SAVE_H2O, "https://saveourh2oplanet.com/", "Save our H2O", "Dublin 087 123 4567")).isNull();
            assertThat(site(SAVE_H2O, "https://savings.ie/", "Savings", "Dublin 087 123 4567")).isNull();
        }

        @Test
        void dominioAVendaNaoESite() {
            assertThat(site(SAVE_H2O, "https://save-h2o.com/", "save-h2o.com", "This domain is for sale! Dublin")).isNull();
        }

        @Test
        void entreOCertoEODuvidosoFicaOCerto() {
            Found found = WebPresence.find(SAVE_H2O, List.of(
                    page("https://saveh2o.ie/", "Water charity", "Cork " + LONG),
                    page("https://save-h2o.com/", "Save H2O", "Dublin 087 123 4567")));

            assertThat(found.website()).isEqualTo(new Link("https://save-h2o.com", true));
        }

        @Test
        void telefoneDeOutroNaoProva() {
            assertThat(site(business("Smyths", "Dublin", "IE", "71234567"), "https://smyths.ie/", "Smyths",
                    "Dublin 087 999 9999 " + LONG)).isEqualTo(new Link("https://smyths.ie", false));
        }

        @Test
        void semTelefoneNemNomeLatinoNaoQuebra() {
            assertThat(WebPresence.find(business("寿司", "Dublin", "IE", null),
                    List.of(page("https://sushi.ie/", "寿司", "Dublin"), page("sem endereço", "x", "y"),
                            page("https://", "", ""), page("https://exemplo.com/a b|c", "x", "y"))))
                    .isEqualTo(Found.NOTHING);
        }
    }

    /** A busca mostra um resumo; a prova está na página inicial do candidato. */
    @Nested
    class PaginaInicial {

        private static final Business SMYTHS = business("Smyths Valeting", "Dublin", "IE", "71234567");

        private static final List<Page> FOUND = List.of(
                page("https://www.yelp.ie/biz/smyths-valeting", "Smyths Valeting", "Dublin"),
                page("https://smythscars.ie/about", "About", "Cars"),
                page("https://www.instagram.com/smythsvaleting/", "Smyths Valeting", "Dublin"),
                page("https://valetingdublin.ie/", "Valeting in Dublin", "Dublin"),
                page("https://www.smythsvaleting.com/prices", "Prices", "From 20"),
                page("https://www.smythsvaleting.com/", "Smyths Valeting", "Home"),
                page("https://sv.ie/", "Smyths Valeting", "Welcome"),
                page("https://blog.example/smyths", "Smyths Valeting", "Dublin"));

        @Test
        void abreSoOsQuePodemSerDeleDoMaisParecidoParaOMenos() {
            assertThat(WebPresence.sitesToOpen(SMYTHS, FOUND))
                    .containsExactly("https://www.smythsvaleting.com", "https://smythscars.ie", "https://sv.ie");
        }

        @Test
        void oTelefoneDaPaginaInicialProva() {
            List<Page> pages = WebPresence.withOpened(SMYTHS, FOUND,
                    page("https://www.smythsvaleting.com", "Home", "tel:+353871234567 " + LONG));

            assertThat(WebPresence.find(SMYTHS, pages).website())
                    .isEqualTo(new Link("https://www.smythsvaleting.com", true));
        }

        /** O resumo deixava em dúvida; a página inteira não fala da cidade nem do telefone: é um xará. */
        @Test
        void aPaginaInicialTambemDesmente() {
            List<Page> doubt = List.of(page("https://smythsvaleting.com/about", "About us", "Family business"));
            Page opened = page("https://smythsvaleting.com", "Smyths Valeting", "Boston, MA. 617 555 0100 " + LONG);

            assertThat(WebPresence.find(SMYTHS, doubt).website())
                    .isEqualTo(new Link("https://smythsvaleting.com", false));
            assertThat(WebPresence.find(SMYTHS, WebPresence.withOpened(SMYTHS, doubt, opened)).website()).isNull();
        }

        /** Site montado por script: o HTML vem vazio e não diz nada. */
        @Test
        void paginaInicialVaziaNaoApagaOQueABuscaMostrou() {
            List<Page> sure = List.of(page("https://smythsvaleting.com/contact", "Contact", "Dublin"));

            assertThat(WebPresence.find(SMYTHS, WebPresence.withOpened(SMYTHS, sure,
                    page("https://smythsvaleting.com", "", ""))).website())
                    .isEqualTo(new Link("https://smythsvaleting.com", true));
        }

        /** O título aberto é "Home"; o nome está no título que a busca mostrou. */
        @Test
        void oTituloDaBuscaContinuaValendo() {
            List<Page> pages = WebPresence.withOpened(SMYTHS, FOUND, page("https://sv.ie", "Home", "087 123 4567 " + LONG));

            assertThat(WebPresence.find(SMYTHS, pages).website()).isEqualTo(new Link("https://sv.ie", true));
        }
    }

    @Nested
    class Redes {

        private Link instagram(Business business, String url, String title, String text) {
            return WebPresence.find(business, List.of(page(url, title, text))).instagram();
        }

        private Link facebook(Business business, String url, String title, String text) {
            return WebPresence.find(business, List.of(page(url, title, text))).facebook();
        }

        @Test
        void perfilComONomeSemCidadeFicaParaConferir() {
            assertThat(instagram(SAVE_H2O, "https://www.instagram.com/saveh2o_carcleaning/?hl=en",
                    "Save H2O (@saveh2o_carcleaning)", "230 Followers"))
                    .isEqualTo(new Link("https://www.instagram.com/saveh2o_carcleaning", false));
            assertThat(instagram(SAVE_H2O, "https://www.instagram.com/saveh2o_dublin/", "Save H2O", "230 Followers"))
                    .isEqualTo(new Link("https://www.instagram.com/saveh2o_dublin", true));
        }

        /** O @ não tem o nome, mas o perfil se chama como o negócio: só o telefone tira a dúvida. */
        @Test
        void oNomeDoPerfilValeMasACidadeSozinhaNaoProva() {
            for (String text : List.of("Car cleaning in Dublin", "230 Followers")) {
                assertThat(instagram(SAVE_H2O, "https://instagram.com/shn.2020/",
                        "Save H2O (@shn.2020) • Instagram photos", text))
                        .isEqualTo(new Link("https://www.instagram.com/shn.2020", false));
            }
            assertThat(instagram(SAVE_H2O, "https://instagram.com/shn.2020/",
                    "Save H2O (@shn.2020) • Instagram photos", "Car cleaning in Dublin. 087 123 4567"))
                    .isEqualTo(new Link("https://www.instagram.com/shn.2020", true));
        }

        /** Caso real de Liverpool (12/2026): há outro SuperShine na cidade, e este saiu como certo. */
        @Test
        void perfilDeUmXaraDaMesmaCidadeFicaParaConferir() {
            assertThat(instagram(business("Uk Super Shine Hand Car Wash", "Liverpool", "GB", "42957591"),
                    "https://www.instagram.com/supershinehq/",
                    "Super Shine (@supershinehq) • Instagram photos and videos", "1,993 Followers. Liverpool"))
                    .isEqualTo(new Link("https://www.instagram.com/supershinehq", false));
        }

        /** Caso real: "lane" é de qualquer rua, e o perfil era de outro lava-rápido, o da Rice Lane. */
        @ParameterizedTest
        @ValueSource(strings = {"Long Lane Hand Car Wash Liverpool", "Moss Lane Hand Car Wash"})
        void soAPalavraDaRuaNaoLigaOPerfilAoNegocio(String name) {
            assertThat(instagram(business(name, "Liverpool", "GB", "88008815"),
                    "https://www.instagram.com/thecarwashlane/",
                    "The Car Wash - Rice Lane (@thecarwashlane) • Instagram photos and videos", "Liverpool")).isNull();
        }

        @Test
        void umNomeComumSemProvaNenhumaNaoEDele() {
            Business bella = business("Bella Salon", "Dublin", "IE", "71234567");

            assertThat(instagram(bella, "https://www.instagram.com/bella/", "Bella (@bella)", "1M Followers")).isNull();
            assertThat(instagram(bella, "https://www.instagram.com/bella/", "Bella (@bella)", "Hair in Dublin"))
                    .isEqualTo(new Link("https://www.instagram.com/bella", false));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "https://www.instagram.com/p/Cxyz123/",
                "https://www.instagram.com/reel/Cxyz123/",
                "https://www.instagram.com/explore/tags/saveh2o/",
                "https://www.instagram.com/explore/locations/1/save-h2o/",
                "https://www.instagram.com/popular/save-h2o/",
                "https://www.instagram.com/",
                "https://www.instagram.com/dublincarwash/"})
        void publicacaoBuscaOuPerfilDeOutroNaoEPerfil(String url) {
            assertThat(instagram(SAVE_H2O, url, "Dublin Car Wash on Instagram: Save H2O!", "Dublin 087 123 4567")).isNull();
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', textBlock = """
                https://www.facebook.com/saveh2o/                       | https://www.facebook.com/saveh2o
                https://m.facebook.com/saveh2o/photos/?ref=page         | https://www.facebook.com/saveh2o
                https://pt-br.facebook.com/SaveH2O.Dublin/posts/123     | https://www.facebook.com/SaveH2O.Dublin
                https://www.facebook.com/p/Save-H2O-61550001234567/     | https://www.facebook.com/p/Save-H2O-61550001234567
                https://www.facebook.com/people/Save-H2O/61550001234567/| https://www.facebook.com/people/Save-H2O/61550001234567
                https://www.facebook.com/pages/Save-H2O/123456          | https://www.facebook.com/pages/Save-H2O/123456
                https://www.facebook.com/profile.php?id=61550001234567  | https://www.facebook.com/profile.php?id=61550001234567
                """)
        void paginaDoFacebookEmQualquerFormato(String url, String expected) {
            assertThat(facebook(SAVE_H2O, url, "Save H2O | Dublin", "Car cleaning. 087 123 4567"))
                    .isEqualTo(new Link(expected, true));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "https://www.facebook.com/groups/dublincars/posts/1/",
                "https://www.facebook.com/events/123/",
                "https://www.facebook.com/marketplace/item/1",
                "https://www.facebook.com/sharer/sharer.php?u=x",
                "https://www.facebook.com/dublinlocals/posts/save-h2o/123"})
        void grupoEventoOuPublicacaoDeOutroNaoEPagina(String url) {
            assertThat(facebook(SAVE_H2O, url, "Save H2O", "Dublin 087 123 4567")).isNull();
        }

        /** O site dele, com certeza, aponta para o perfil: não precisa ter o nome no @. */
        @Test
        void oSiteDeleDizQualEOPerfil() {
            Found found = WebPresence.find(SAVE_H2O, List.of(page("https://save-h2o.com/", "Save H2O", """
                    Dublin 087 123 4567 [Instagram](https://www.instagram.com/shn2020/) [x](https://instagram.com/wix)
                    [Facebook](https://www.facebook.com/shn.dublin) [share](https://www.facebook.com/sharer/sharer.php)""")));

            assertThat(found.instagram()).isEqualTo(new Link("https://www.instagram.com/shn2020", true));
            assertThat(found.facebook()).isEqualTo(new Link("https://www.facebook.com/shn.dublin", true));
        }

        @Test
        void siteComVariosPerfisNaoEscolheNenhum() {
            assertThat(WebPresence.find(SAVE_H2O, List.of(page("https://save-h2o.com/", "Save H2O", """
                    Dublin 087 123 4567 https://instagram.com/parceiro1 https://instagram.com/parceiro2""")))
                    .instagram()).isNull();
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            Save H2O Mobile Car Dry Cleaning   ; Save H2O Mobile Car Dry Cleaning Dublin
            Elite Shine | Best valeting        ; Elite Shine Dublin
            Dublin Shine Room                  ; Dublin Shine Room
            """)
    void aPerguntaEONomeSemOSloganComACidade(String name, String query) {
        assertThat(WebPresence.query(business(name, "Dublin", "IE", null))).isEqualTo(query);
    }

    /** A busca na web às vezes não mostra um site que existe: tento o endereço que ele teria. */
    @Nested
    class PeloNome {

        /** O caso real: o site tem o telefone dele, e a busca não o mostrou. */
        private static final Business AZLAN = new Business("Azlan driving school( Automatic)", "driving school",
                List.of("Sheffield"), null, "GB", "92759102");

        @Test
        void tentaONomeInteiroEAsPrimeirasPalavrasComAsTerminacoesDoPais() {
            assertThat(WebPresence.guesses(AZLAN))
                    .contains("azlandrivingschool.co.uk", "azlandrivingschool.com", "azlan.co.uk", "azlan-driving.com")
                    .hasSizeLessThanOrEqualTo(AddressGuess.MAX).doesNotHaveDuplicates();
        }

        @ParameterizedTest
        @CsvSource(delimiter = ';', textBlock = """
                Costurata - Arranjos e Costuras ; Lisboa   ; PT ; costurata.pt
                Silva & Filhos Lda              ; Porto    ; PT ; silvaefilhos.pt
                Sartoria Rossi & Figli S.r.l.   ; Torino   ; IT ; sartoriarossiefigli.it
                Murphy's Plumbing & Heating Ltd ; Cork     ; IE ; murphysplumbingandheating.ie
                Torres y Asociados              ; Santiago ; CL ; torresyasociados.cl
                Auto Ščerba                     ; Wrocław  ; PL ; autoscerba.pl
                """)
        void escreveComoONegocioEscreveria(String name, String city, String country, String expected) {
            assertThat(WebPresence.guesses(business(name, city, country, null))).contains(expected);
        }

        @ParameterizedTest
        @ValueSource(strings = {"Dublin", "Ray", "洗车"})
        void nomeCurtoOuSoACidadeNaoSeAdivinha(String name) {
            assertThat(WebPresence.guesses(business(name, "Dublin", "IE", "71234567"))).isEmpty();
        }

        private static Found guess(Business business, Page... opened) {
            return WebPresence.find(business, List.of(), Bio.NONE, List.of(opened));
        }

        @Test
        void comOTelefoneDeleOPalpiteEDele() {
            assertThat(guess(AZLAN, page("https://azlandrivingschool.com", "Azlan Driving School",
                    "Call 07492 759102. https://www.instagram.com/azlan.cars/ " + LONG)))
                    .isEqualTo(new Found(new Link("https://azlandrivingschool.com", true),
                            new Link("https://www.instagram.com/azlan.cars", true), null));
        }

        /** O nome no endereço fui eu que escrevi: sozinho não prova, nem com a terminação do país. */
        @Test
        void semTelefoneNemCidadeEDeOutroComOMesmoNome() {
            assertThat(guess(AZLAN, page("https://azlandrivingschool.co.uk", "Azlan Driving School", "Lessons in Leeds. " + LONG),
                    page("https://azlan.co.uk", "Azlan", ""))).isEqualTo(Found.NOTHING);
        }

        /** Caso real: mauropereira.pt é de um consultor imobiliário, também de Lisboa. O massagista continua sem site. */
        @Test
        void comACidadeSemOTelefoneFicaParaConferir() {
            Business mauro = new Business("Mauro Sá Pereira - Recovery | Massage Therapy", "Massagista", List.of("Lisboa"),
                    "Lisboa", "PT", null);
            Page other = page("https://mauropereira.pt", "Mauro Pereira | Consultor Imobiliário na Grande Lisboa", LONG);

            assertThat(WebPresence.guesses(mauro)).contains("mauropereira.pt");
            assertThat(guess(mauro, other).website()).isEqualTo(new Link("https://mauropereira.pt", false));
        }

        /** Casos reais: dundrum.ie é o shopping, e florista.pt entrega no Porto mas não é a Florista Luziflor. */
        @ParameterizedTest
        @CsvSource({"Dundrum Car Wash, https://dundrum.ie", "Burke Murphy Valeting, https://murphy.ie",
                "Dublin Car Wash, https://dublincarwash.ie"})
        void semONomeInteiroQueIdentificaSoOTelefoneServe(String name, String url) {
            Business business = business(name, "Dublin", "IE", "71234567");

            assertThat(guess(business, page(url, name, "We work in Dublin. " + LONG))).isEqualTo(Found.NOTHING);
            assertThat(guess(business, page(url, name, "Dublin 087 123 4567. " + LONG)).website())
                    .isEqualTo(new Link(url, true));
        }

        @Test
        void oEnderecoQueLevaAoFacebookEUmFacebook() {
            Found found = guess(AZLAN, page("https://www.facebook.com/azlandrivingschool", "Azlan driving school",
                    "07492 759102 Sheffield"));

            assertThat(found.website()).isNull();
            assertThat(found.facebook()).isEqualTo(new Link("https://www.facebook.com/azlandrivingschool", true));
        }

        /** O que a busca mostrou com certeza vale mais; o duvidoso dela perde para o palpite com o telefone. */
        @Test
        void entreABuscaEOPalpiteFicaOMaisCerto() {
            Page doubt = page("https://azlan.com", "Azlan", "Sheffield. " + LONG);
            Page sure = page("https://azlandrivingschool.com", "Azlan", "07492 759102");

            assertThat(WebPresence.find(AZLAN, List.of(doubt), Bio.NONE, List.of(sure)).website())
                    .isEqualTo(new Link("https://azlandrivingschool.com", true));
            assertThat(WebPresence.find(AZLAN, List.of(sure), Bio.NONE, List.of(doubt)).website())
                    .isEqualTo(new Link("https://azlandrivingschool.com", true));
        }
    }

    /** linktr.ee: não é site, mas o dono costuma pôr ali o link do site de verdade. */
    @Nested
    class PaginaDeLinks {

        private static final String LINKTREE = "https://linktr.ee/trainwithbrainpt";
        /** O caso real: o "site" da ficha do Google é o Linktree, e o site dele está lá dentro. */
        private static final Business TRAIN = new Business("TRAINwithBRAIN EUL", "personal trainer", List.of("Lisboa"),
                null, "PT", "12056115");

        private static Page linktree(String links) {
            return page(LINKTREE, "TRAINwithBRAIN | Linktree", links + " https://linktr.ee/s/about https://linktr.ee/privacy");
        }

        @ParameterizedTest
        @CsvSource({"https://linktr.ee/x,true", "https://www.beacons.ai/x,true", "https://bio.site/x,true",
                "https://taplink.cc/x,true", "https://linktree-dele.com,false", "https://instagram.com/x,false", ",false"})
        void reconheceAPaginaDeLinks(String url, boolean expected) {
            assertThat(WebPresence.isBioLink(url)).isEqualTo(expected);
        }

        @Test
        void abreADaFichaDoGoogleEDepoisADaBuscaComONomeDele() {
            List<Page> pages = List.of(page("https://linktr.ee/outrapessoa", "", ""),
                    page("https://beacons.ai/trainwithbrain", "", ""), page("https://trainwithbrain.pt", "", ""));

            assertThat(WebPresence.biosToOpen(TRAIN, LINKTREE, pages))
                    .containsExactly(LINKTREE, "https://beacons.ai/trainwithbrain");
            assertThat(WebPresence.biosToOpen(TRAIN, "https://trainwithbrain.pt", List.of())).isEmpty();
            assertThat(WebPresence.biosToOpen(TRAIN, null, List.of())).isEmpty();
        }

        /** A da busca pode ser de um xará: só serve com o telefone dele, quase sempre no botão do WhatsApp. */
        @Test
        void aDaBuscaSoEDeleComOTelefone() {
            Page whatsapp = linktree("https://wa.me/351912056115");

            assertThat(WebPresence.isOwnBio(TRAIN, LINKTREE, linktree(""))).isTrue();
            assertThat(WebPresence.isOwnBio(TRAIN, null, linktree(""))).isFalse();
            assertThat(WebPresence.isOwnBio(TRAIN, null, whatsapp)).isTrue();
        }

        @Test
        void soOsLinksQuePodemSerSiteComOsDoNomeNaFrente() {
            assertThat(WebPresence.sitesInBio(TRAIN, linktree("https://www.instagram.com/x/ https://wa.me/351912056115 "
                    + "https://booksy.com/pt-pt/1_x https://schema.org https://bit.ly/3x https://parceiro.pt/loja https://trainwithbrainpt.lovable.app/?utm=linktree")))
                    .containsExactly("https://trainwithbrainpt.lovable.app", "https://parceiro.pt");
        }

        /** Página montada por script, sem texto nenhum: o link na página dele já é a prova. */
        @Test
        void comONomeNoEnderecoOSiteEDeleSemOutraProva() {
            Bio bio = new Bio(linktree("https://trainwithbrainpt.lovable.app https://www.instagram.com/twb.oficial/"),
                    List.of(page("https://trainwithbrainpt.lovable.app", "", "")));

            Found found = WebPresence.find(TRAIN, List.of(), bio, List.of());

            assertThat(found.website()).isEqualTo(new Link("https://trainwithbrainpt.lovable.app", true));
            assertThat(found.instagram()).isEqualTo(new Link("https://www.instagram.com/twb.oficial", true));
        }

        private static Found withSites(Page... sites) {
            return WebPresence.find(TRAIN, List.of(), new Bio(linktree(""), List.of(sites)), List.of());
        }

        /** No Linktree também há link de parceiro, de loja, do curso que ele fez. */
        @Test
        void semONomeNoEnderecoPrecisaDeProva() {
            Page partner = page("https://parceiro.pt", "Parceiro", "Loja de suplementos. " + LONG);
            Page own = page("https://estudio27.pt", "TRAINwithBRAIN EUL", "Ligue +351 912 056 115. " + LONG);

            assertThat(withSites(partner)).isEqualTo(Found.NOTHING);
            assertThat(withSites(partner, own).website()).isEqualTo(new Link("https://estudio27.pt", true));
        }

        @Test
        void dominioAVendaNoLinktreeNaoESite() {
            assertThat(withSites(page("https://trainwithbrain.pt", "Domain for sale", "Buy this domain")))
                    .isEqualTo(Found.NOTHING);
        }
    }
}
