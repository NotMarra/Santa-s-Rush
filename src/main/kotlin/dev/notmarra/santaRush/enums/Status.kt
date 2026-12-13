package dev.notmarra.santaRush.enums

enum class Status {
    STARTING,   // server se ještě načítá
    WAITING,    // lobby + odpočet
    IN_GAME,    // probíhá hra
    ENDING      // vyhlášení výsledků, pak se hráči pošlou do lobby / server se vypne
}
