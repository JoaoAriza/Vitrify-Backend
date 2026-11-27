package com.joao.vitrify.outreach.phone;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PhoneController {

    private final PhoneNumbers phones;

    PhoneController(PhoneNumbers phones) {
        this.phones = phones;
    }

    /** Feedback ao vivo no formulário: válido? celular? qual fuso? */
    @GetMapping("/api/phone-numbers/inspect")
    PhoneInfo inspect(@RequestParam String number, @RequestParam String country) {
        return phones.inspect(number, country);
    }
}
