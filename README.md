# LOW ISO 1.0.0
Offline Android kalkulačka pro nízkocitlivé fotografické materiály. Android 6+.
Výpočet: t = t1 × ISO1/ISO2 × (N2/N1)^2 × 2^EV × (výtah/ohnisko)^2.
Volitelná empirická korekce reciprocity: t_corr = t_ref × (t/t_ref)^p pro t > t_ref. Hodnoty p a t_ref jsou uživatelské, nikoli odvozené z ISO. Bez korekce nastavte p=1. Časovač je určen pro otevřenou aplikaci, bez záruky upozornění na pozadí. Profily i poslední hodnoty jsou lokální.
GitHub Actions sestaví debug APK. Pro stabilní aktualizace je potřeba trvalý podpisový klíč; automatický debug podpis není distribuční podpis.

## 1.1.0 — fotoaparát jako expozimetr
Zadní fotoaparát přes Camera2: odrazové měření z automatické expozice, EV100 = log2(N²/t × 100/ISO). Výsledná kalibrace je aditivní posun EV uložený pro konkrétní ID fotoaparátu. Při nedostupných expozičních metadatech nelze měřit; režim ručního kalkulátoru zůstává funkční. Nejde o luxmetr ani certifikovaný bodový expozimetr. Přesnost ověřte referenčním expozimetrem za stejného osvětlení; pozor na krajní rozsah telefonu, protisvětlo a spektrální citlivost filmu. Náhled se neukládá. Debug podpis může být jiný než v 1.0.0.

## 1.2.0
ISO filmu/EI a pracovní clona jsou trvale nahoře v živém expozimetru; výsledný čas se přepočítává za chodu včetně dříve nastavených korekcí. Tlačítko Použít přenese měření i obě hodnoty do kalkulátoru. ISO snímače je oddělený údaj.

## 1.2.1
Automatické ISO a clona snímače telefonu nejsou zobrazovány. Slouží pouze k internímu odvození EV100. Zobrazené ISO a clona v živém expozimetru jsou hodnoty zadané uživatelem pro filmový fotoaparát; automatika je nemění.

## 2.0.0
Hlavní obrazovka je expozimetr: pevné ISO filmu a clona, živé či ruční EV100, aretace, přímý časovač. ISO a clona telefonu nejsou zobrazeny. Optika: volné hodnoty, logaritmická stupnice f/1 až f/4096, pinhole L/d. Samostatně zapínatelné korekce: měch, více filtrů ND/EV/faktor, transmise nebo T-stop (nikoli obojí), přibližná cos^4 lokální korekce okraje pinhole, vlastní EV a reciprocita (exponent nebo individuální tabulka s logaritmickou interpolací bez extrapolace nad rozsahem). V režimu pinhole se měch a transmise objektivu neuplatní. Profily uchovávají ISO a reciprocitu. Časovač v otevřené aplikaci, do jednoho roku; zvuk závisí na nastavení telefonu. CI obsahuje testy expoziční matematiky. Debug APK není podepsána trvalým distribučním klíčem.

## 2.1.0
AUTO reciprocity: default p=1.3 above 1 s, illustrative sensitivity scenarios p=1.1 and 1.7, uncorrected linear time also displayed. Not a confidence interval or film-specific prediction. Button on main screen selects AUTO, off, custom exponent/preset or empirical curve. Existing enabled custom corrections are preserved; previously disabled correction becomes AUTO at first migration, and can be disabled again. Material profiles retain mode. Tests cover AUTO and correction ordering.

## 2.1.1
Preview fit-center with sensor orientation and display rotation, fixed preview position above variable-length correction text, fixed exposure readout height. Meter updates at most four times per second from median/smoothed values. Briefly retains last reading with explicit stale label; cannot lock or start a new timer using stale data. Physical-device preview still needs verification.
