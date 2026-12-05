/*
 * 100 fest eingebaute Allgemeinwissensfragen.
 * Beide Sprachfassungen gehören jeweils zu derselben Frage.
 * Primärsprache ist Lettisch (Großanzeige), Englisch steht darunter.
 * Die Antworten werden nur auf ausdrücklichen Wunsch der Spielleitung
 * eingeblendet und niemals automatisch angezeigt.
 */
(function (root, factory) {
  if (typeof module === "object" && module.exports) {
    module.exports = factory();
  } else {
    root.ChristmasQuestions = factory();
  }
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  "use strict";

  const QUESTIONS = [
    { id: "q001", lv: "Cik kontinentu ir uz Zemes?", en: "How many continents are there on Earth?", answerLv: "Septiņi", answerEn: "Seven" },
    { id: "q002", lv: "Kurš ir lielākais okeāns uz Zemes?", en: "Which is the largest ocean on Earth?", answerLv: "Klusais okeāns", answerEn: "The Pacific Ocean" },
    { id: "q003", lv: "Kura planēta ir pazīstama kā Sarkanā planēta?", en: "Which planet is known as the Red Planet?", answerLv: "Marss", answerEn: "Mars" },
    { id: "q004", lv: "Kāda ir ūdens ķīmiskā formula?", en: "What is the chemical formula for water?", answerLv: "H₂O", answerEn: "H₂O" },
    { id: "q005", lv: "Kāda ir Francijas galvaspilsēta?", en: "What is the capital of France?", answerLv: "Parīze", answerEn: "Paris" },
    { id: "q006", lv: "Kurš ir lielākais zīdītājs pasaulē?", en: "Which is the largest mammal in the world?", answerLv: "Zilais valis", answerEn: "The blue whale" },
    { id: "q007", lv: "Cik kāju ir zirneklim?", en: "How many legs does a spider have?", answerLv: "Astoņas", answerEn: "Eight" },
    { id: "q008", lv: "Kura valsts ir bota formā?", en: "Which country is shaped like a boot?", answerLv: "Itālija", answerEn: "Italy" },
    { id: "q009", lv: "Kura ir lielākā valsts pasaulē pēc platības?", en: "Which is the largest country in the world by area?", answerLv: "Krievija", answerEn: "Russia" },
    { id: "q010", lv: "Kāda ir Latvijas galvaspilsēta?", en: "What is the capital of Latvia?", answerLv: "Rīga", answerEn: "Riga" },
    { id: "q011", lv: "Kurš dzīvnieks ir garākais sauszemes dzīvnieks?", en: "Which animal is the tallest land animal?", answerLv: "Žirafe", answerEn: "The giraffe" },
    { id: "q012", lv: "Kurš putns nevar lidot un ir lielākais putns pasaulē?", en: "Which bird cannot fly and is the largest bird in the world?", answerLv: "Strauss", answerEn: "The ostrich" },
    { id: "q013", lv: "Kurš dzīvnieks ir pazīstams ar savu snuķi?", en: "Which animal is famous for its trunk?", answerLv: "Zilonis", answerEn: "The elephant" },
    { id: "q014", lv: "Kurš dzīvnieks var mainīt savas ādas krāsu?", en: "Which animal can change the color of its skin?", answerLv: "Hameleons", answerEn: "The chameleon" },
    { id: "q015", lv: "Kurš dzīvnieks būvē dambjus upēs?", en: "Which animal builds dams in rivers?", answerLv: "Bebrs", answerEn: "The beaver" },
    { id: "q016", lv: "Kā sauc lauvu grupu?", en: "What is a group of lions called?", answerLv: "Lauvu bars", answerEn: "A pride" },
    { id: "q017", lv: "Kurš dzīvnieks nēsā savus mazuļus somiņā?", en: "Which animal carries its young in a pouch?", answerLv: "Ķengurs", answerEn: "The kangaroo" },
    { id: "q018", lv: "Kuru dzīvnieku bieži sauc par tuksneša kuģi?", en: "Which animal is often called the ship of the desert?", answerLv: "Kamielis", answerEn: "The camel" },
    { id: "q019", lv: "Kurš ir ātrākais sauszemes dzīvnieks?", en: "Which is the fastest land animal?", answerLv: "Gepards", answerEn: "The cheetah" },
    { id: "q020", lv: "Kuram dzīvniekam ir melnas un baltas svītras?", en: "Which animal has black and white stripes?", answerLv: "Zebra", answerEn: "The zebra" },
    { id: "q021", lv: "Kura ir lielākā lielo kaķu suga?", en: "Which is the largest species of big cat?", answerLv: "Tīģeris", answerEn: "The tiger" },
    { id: "q022", lv: "Kurš kukainis ražo medu?", en: "Which insect produces honey?", answerLv: "Bite", answerEn: "The bee" },
    { id: "q023", lv: "Kā sauc jaunu suni?", en: "What is a young dog called?", answerLv: "Kucēns", answerEn: "A puppy" },
    { id: "q024", lv: "Kuram jūras dzīvniekam ir astoņas rokas?", en: "Which sea animal has eight arms?", answerLv: "Astoņkājis", answerEn: "The octopus" },
    { id: "q025", lv: "Kurā puslodē dzīvo lielākā daļa pingvīnu?", en: "In which hemisphere do most penguins live?", answerLv: "Dienvidu puslodē", answerEn: "The Southern Hemisphere" },
    { id: "q026", lv: "Par ko pārvēršas kāpuri?", en: "What do caterpillars become?", answerLv: "Tauriņi", answerEn: "Butterflies" },
    { id: "q027", lv: "Kurš putns ir miera simbols?", en: "Which bird is a symbol of peace?", answerLv: "Balodis", answerEn: "The dove" },
    { id: "q028", lv: "Ko bites vāc no ziediem?", en: "What do bees collect from flowers?", answerLv: "Nektāru", answerEn: "Nectar" },
    { id: "q029", lv: "Kuru dzīvnieku bieži sauc par cilvēka labāko draugu?", en: "Which animal is often called man's best friend?", answerLv: "Suns", answerEn: "The dog" },
    { id: "q030", lv: "Kā sauc jaunu kaķi?", en: "What is a young cat called?", answerLv: "Kaķēns", answerEn: "A kitten" },
    { id: "q031", lv: "Kuram jūras iemītniekam ir piecas rokas un spēja tās atjaunot?", en: "Which sea creature has five arms and can regrow them?", answerLv: "Jūras zvaigzne", answerEn: "The starfish" },
    { id: "q032", lv: "Kurš dzīvnieks labprāt kāpj kokos un tam ir kupla aste?", en: "Which animal likes to climb trees and has a bushy tail?", answerLv: "Vāvere", answerEn: "The squirrel" },
    { id: "q033", lv: "Kura planēta atrodas vistuvāk Saulei?", en: "Which planet is closest to the Sun?", answerLv: "Merkurs", answerEn: "Mercury" },
    { id: "q034", lv: "Kura ir lielākā planēta mūsu Saules sistēmā?", en: "Which is the largest planet in our solar system?", answerLv: "Jupiters", answerEn: "Jupiter" },
    { id: "q035", lv: "Kura planēta ir pazīstama ar saviem gredzeniem?", en: "Which planet is famous for its rings?", answerLv: "Saturns", answerEn: "Saturn" },
    { id: "q036", lv: "Kas atrodas mūsu Saules sistēmas centrā?", en: "What is at the center of our solar system?", answerLv: "Saule", answerEn: "The Sun" },
    { id: "q037", lv: "Kuru gāzi augi uzņem no gaisa fotosintēzes laikā?", en: "Which gas do plants absorb from the air for photosynthesis?", answerLv: "Oglekļa dioksīdu", answerEn: "Carbon dioxide" },
    { id: "q038", lv: "Kura gāze cilvēkiem ir nepieciešama elpošanai?", en: "Which gas do humans need to breathe?", answerLv: "Skābekli", answerEn: "Oxygen" },
    { id: "q039", lv: "Kura gāze veido lielāko daļu Zemes atmosfēras?", en: "Which gas makes up most of Earth's atmosphere?", answerLv: "Slāpekli", answerEn: "Nitrogen" },
    { id: "q040", lv: "Kādā temperatūrā ūdens vārās jūras līmenī?", en: "At what temperature does water boil at sea level?", answerLv: "100 °C", answerEn: "100 °C" },
    { id: "q041", lv: "Kādā temperatūrā ūdens sasalst jūras līmenī?", en: "At what temperature does water freeze at sea level?", answerLv: "0 °C", answerEn: "0 °C" },
    { id: "q042", lv: "Kā sauc sasalušu ūdeni?", en: "What is frozen water called?", answerLv: "Ledus", answerEn: "Ice" },
    { id: "q043", lv: "Kā sauc procesu, kurā šķidrums pārvēršas gāzē?", en: "What is the process called when a liquid turns into a gas?", answerLv: "Iztvaikošana", answerEn: "Evaporation" },
    { id: "q044", lv: "Kas ir dzīvības pamatvienība?", en: "What is the basic unit of life?", answerLv: "Šūna", answerEn: "The cell" },
    { id: "q045", lv: "Kurš ir lielākais cilvēka ķermeņa orgāns?", en: "Which is the largest organ of the human body?", answerLv: "Āda", answerEn: "The skin" },
    { id: "q046", lv: "Kurš ir garākais kauls cilvēka ķermenī?", en: "Which is the longest bone in the human body?", answerLv: "Augšstilba kauls", answerEn: "The femur (thigh bone)" },
    { id: "q047", lv: "Kuru vitamīnu mūsu ķermenis ražo saules gaismā?", en: "Which vitamin does our body produce with sunlight?", answerLv: "D vitamīnu", answerEn: "Vitamin D" },
    { id: "q048", lv: "Kura ir cietākā dabiskā viela?", en: "What is the hardest natural substance?", answerLv: "Dimants", answerEn: "The diamond" },
    { id: "q049", lv: "Kāds spēks pievelk objektus pret Zemi?", en: "What force pulls objects toward Earth?", answerLv: "Gravitācija", answerEn: "Gravity" },
    { id: "q050", lv: "Kādu instrumentu izmanto temperatūras mērīšanai?", en: "What instrument is used to measure temperature?", answerLv: "Termometrs", answerEn: "A thermometer" },
    { id: "q051", lv: "Kā sauc Zemes cieto ārējo slāni?", en: "What is Earth's rigid outer layer called?", answerLv: "Zemes garoza", answerEn: "The crust" },
    { id: "q052", lv: "Cik dienu ir garajā gadā?", en: "How many days are in a leap year?", answerLv: "366", answerEn: "366" },
    { id: "q053", lv: "Cik stundu ir dienā?", en: "How many hours are in a day?", answerLv: "24", answerEn: "24" },
    { id: "q054", lv: "Cik minūšu ir stundā?", en: "How many minutes are in an hour?", answerLv: "60", answerEn: "60" },
    { id: "q055", lv: "Cik nulles ir tūkstotī?", en: "How many zeros are in one thousand?", answerLv: "Trīs", answerEn: "Three" },
    { id: "q056", lv: "Cik malu ir sešstūrim?", en: "How many sides does a hexagon have?", answerLv: "Sešas", answerEn: "Six" },
    { id: "q057", lv: "Kāda krāsa veidojas, sajaucot zilu un dzeltenu?", en: "What color do blue and yellow make?", answerLv: "Zaļa", answerEn: "Green" },
    { id: "q058", lv: "Kurai planētai ir Lielais sarkanais plankums?", en: "Which planet has the Great Red Spot?", answerLv: "Jupiters", answerEn: "Jupiter" },
    { id: "q059", lv: "Kā sauc atoma centru?", en: "What is the center of an atom called?", answerLv: "Kodols", answerEn: "The nucleus" },
    { id: "q060", lv: "Kurš dabiskais pavadonis riņķo ap Zemi?", en: "Which natural satellite orbits Earth?", answerLv: "Mēness", answerEn: "The Moon" },
    { id: "q061", lv: "Kura planēta atrodas vistālāk no Saules?", en: "Which planet is farthest from the Sun?", answerLv: "Neptūns", answerEn: "Neptune" },
    { id: "q062", lv: "Kā sauc galaktiku, kurā atrodas Zeme?", en: "What is the name of the galaxy that contains Earth?", answerLv: "Piena Ceļš", answerEn: "The Milky Way" },
    { id: "q063", lv: "Kāda ir gvakamoles galvenā sastāvdaļa?", en: "What is the main ingredient in guacamole?", answerLv: "Avokado", answerEn: "Avocado" },
    { id: "q064", lv: "Kā sauc kaltētu vīnogu?", en: "What is a dried grape called?", answerLv: "Rozīne", answerEn: "A raisin" },
    { id: "q065", lv: "Kuru graudu parasti izmanto maizes gatavošanai?", en: "Which grain is commonly used to make bread?", answerLv: "Kvieši", answerEn: "Wheat" },
    { id: "q066", lv: "Kuram auglim ir tāds pats nosaukums kā tā krāsai?", en: "Which fruit has the same name as its color?", answerLv: "Apelsīns", answerEn: "An orange" },
    { id: "q067", lv: "Kurš dārzenis var likt tev raudāt, kad to sagriež?", en: "Which vegetable can make you cry when you cut it?", answerLv: "Sīpols", answerEn: "An onion" },
    { id: "q068", lv: "Kuram itāļu ēdienam ir apaļa mīklas pamatne, tomāti un siers?", en: "Which Italian dish has a round dough base, tomato and cheese?", answerLv: "Pica", answerEn: "Pizza" },
    { id: "q069", lv: "Kurš populārs karstais dzēriens tiek gatavots no grauzdētām pupiņām?", en: "Which popular hot drink is made from roasted beans?", answerLv: "Kafija", answerEn: "Coffee" },
    { id: "q070", lv: "Kuru dzelteno augli pērtiķi bieži ēd?", en: "Which yellow fruit do monkeys often eat?", answerLv: "Banāns", answerEn: "A banana" },
    { id: "q071", lv: "Kuru piena produktu bieži izmanto uz picas?", en: "Which dairy product is often used on pizza?", answerLv: "Siers", answerEn: "Cheese" },
    { id: "q072", lv: "Kurš ēdiens tiek gatavots no kakao pupiņām?", en: "Which food is made from cacao beans?", answerLv: "Šokolāde", answerEn: "Chocolate" },
    { id: "q073", lv: "Kāda ir humusa galvenā sastāvdaļa?", en: "What is the main ingredient in hummus?", answerLv: "Aunazirņi", answerEn: "Chickpeas" },
    { id: "q074", lv: "Kurš citrusauglis ir skābs un bagāts ar C vitamīnu?", en: "Which citrus fruit is sour and rich in vitamin C?", answerLv: "Citrons", answerEn: "A lemon" },
    { id: "q075", lv: "Kuru riekstu izmanto marcipāna gatavošanai?", en: "Which nut is used to make marzipan?", answerLv: "Mandele", answerEn: "Almonds" },
    { id: "q076", lv: "Kuru meksikāņu plāno maizi gatavo no kukurūzas vai kviešiem?", en: "Which flatbread from Mexico is made from corn or wheat?", answerLv: "Tortilja", answerEn: "A tortilla" },
    { id: "q077", lv: "Kurš sarakstīja Romeo un Džuljetu?", en: "Who wrote Romeo and Juliet?", answerLv: "Viljams Šekspīrs", answerEn: "William Shakespeare" },
    { id: "q078", lv: "Kurš gleznoja Monu Lizu?", en: "Who painted the Mona Lisa?", answerLv: "Leonardo da Vinči", answerEn: "Leonardo da Vinci" },
    { id: "q079", lv: "Kurš sarakstīja Mazo princi?", en: "Who wrote The Little Prince?", answerLv: "Antuāns de Sent-Ekziperī", answerEn: "Antoine de Saint-Exupéry" },
    { id: "q080", lv: "Kurš gleznoja Siksta kapelas griestus?", en: "Who painted the ceiling of the Sistine Chapel?", answerLv: "Mikelandželo", answerEn: "Michelangelo" },
    { id: "q081", lv: "Kurā valstī aizsākās Olimpiskās spēles?", en: "In which country did the Olympic Games originate?", answerLv: "Grieķija", answerEn: "Greece" },
    { id: "q082", lv: "Kā sauc tradicionālo japāņu apģērbu?", en: "What is the traditional Japanese garment called?", answerLv: "Kimono", answerEn: "A kimono" },
    { id: "q083", lv: "Kuram instrumentam ir 88 taustiņi?", en: "Which instrument has 88 keys?", answerLv: "Klavieres", answerEn: "The piano" },
    { id: "q084", lv: "Kuram instrumentam parasti ir sešas stīgas?", en: "Which instrument typically has six strings?", answerLv: "Ģitāra", answerEn: "The guitar" },
    { id: "q085", lv: "Kurš mākslinieks ir slavens ar to, ka nogrieza daļu savas auss?", en: "Which artist famously cut off part of his ear?", answerLv: "Vinsents van Gogs", answerEn: "Vincent van Gogh" },
    { id: "q086", lv: "Kurā pasakā ir stikla kurpīte?", en: "Which fairy tale features a glass slipper?", answerLv: "Pelnrušķīte", answerEn: "Cinderella" },
    { id: "q087", lv: "Kurus svētkus daudzās valstīs atzīmē 25. decembrī?", en: "Which holiday is celebrated on December 25 in many countries?", answerLv: "Ziemassvētki", answerEn: "Christmas" },
    { id: "q088", lv: "Kuram ziemeļbriedim ir sarkans deguns?", en: "Which reindeer has a red nose?", answerLv: "Rūdolfs", answerEn: "Rudolph" },
    { id: "q089", lv: "Kura valsts ir pazīstama ar tango?", en: "Which country is famous for the tango?", answerLv: "Argentīna", answerEn: "Argentina" },
    { id: "q090", lv: "Kura valsts ir pazīstama ar suši?", en: "Which country is famous for sushi?", answerLv: "Japāna", answerEn: "Japan" },
    { id: "q091", lv: "Kurš bija pirmais cilvēks, kurš staigāja pa Mēnesi?", en: "Who was the first person to walk on the Moon?", answerLv: "Nīls Armstrongs", answerEn: "Neil Armstrong" },
    { id: "q092", lv: "Kurā pilsētā atrodas Eifeļa tornis?", en: "In which city is the Eiffel Tower?", answerLv: "Parīze", answerEn: "Paris" },
    { id: "q093", lv: "Cik riteņu ir velosipēdam?", en: "How many wheels does a bicycle have?", answerLv: "Divi", answerEn: "Two" },
    { id: "q094", lv: "Kurš mēnesis nāk pēc novembra?", en: "Which month comes after November?", answerLv: "Decembris", answerEn: "December" },
    { id: "q095", lv: "Cik dienu ir nedēļā?", en: "How many days are in a week?", answerLv: "Septiņas", answerEn: "Seven" },
    { id: "q096", lv: "Kurš ir gada pirmais mēnesis?", en: "What is the first month of the year?", answerLv: "Janvāris", answerEn: "January" },
    { id: "q097", lv: "Kurš gadalaiks nāk pēc vasaras?", en: "Which season comes after summer?", answerLv: "Rudens", answerEn: "Autumn" },
    { id: "q098", lv: "Kas ir pretējs ziemeļiem?", en: "What is the opposite of north?", answerLv: "Dienvidi", answerEn: "South" },
    { id: "q099", lv: "Cik vienas futbola komandas spēlētāju atrodas laukumā?", en: "How many players from one soccer team are on the field?", answerLv: "11", answerEn: "11" },
    { id: "q100", lv: "Cik sekunžu ir minūtē?", en: "How many seconds are in a minute?", answerLv: "60", answerEn: "60" }
  ];

  const byId = Object.create(null);
  QUESTIONS.forEach(function (q) {
    byId[q.id] = q;
  });

  return Object.freeze({
    QUESTIONS: QUESTIONS,
    getById: function (id) { return byId[id] || null; },
    count: QUESTIONS.length
  });
});
