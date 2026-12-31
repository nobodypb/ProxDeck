package de.proxdeck
import org.junit.Assert.*
import org.junit.Test

class AccessTest {
    @Test fun factorFormats() {
        assertEquals("recovery:1234-abcd",secondFactor("recovery","1234-abcd"))
        val y="c".repeat(44)
        assertEquals("yubico:$y",secondFactor("yubico",y))
        assertThrows(IllegalArgumentException::class.java){secondFactor("recovery","abc:123456")}
        assertThrows(IllegalArgumentException::class.java){secondFactor("totp","abcd1234")}
    }
    @Test fun separatedTokensAndValidation() {
        val form=tokenForm("reader@pve")
        assertEquals("1",form.payload(mapOf("_token" to "app","expire" to "0"))["privsep"])
        assertThrows(IllegalArgumentException::class.java){form.payload(mapOf("_token" to "../bad","expire" to "0"))}
    }
    @Test fun passwordScope() {
        val f=userForm(null)
        val p=mapOf("userid" to "lab@pve","password" to " test ","enable" to "1")
        assertEquals(" test ",f.payload(p)["password"])
        assertThrows(IllegalArgumentException::class.java){f.payload(p+("userid" to "lab@pam"))}
    }
}
