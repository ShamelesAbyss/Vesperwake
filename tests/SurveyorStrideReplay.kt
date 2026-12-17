package com.shamelessabyss.vesperwake.core
import java.security.MessageDigest
fun main() {
    val bytes=MessageDigest.getInstance("SHA-256")
    for(seed in listOf(6L,-117L,-8L)) {
        var world=Sandbox.begin(seed)
        repeat(1024){tick->
            val magnitude=if(tick%49<32) 0.34+(tick%7)*.11 else 0.0
            world.tick(Input(jump=tick%23==0,moveAxis=if(tick%243<137) magnitude else -magnitude))
            val exact=world.encode()
            bytes.update(exact)
            if(tick%117==0) world=Sandbox.decode(exact)
        }
    }
    println(bytes.digest().joinToString("") {"%02x".format(it)})
}
