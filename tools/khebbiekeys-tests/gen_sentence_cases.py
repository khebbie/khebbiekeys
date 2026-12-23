#!/usr/bin/env python3
"""Generates a fixed-seed fat-finger typo test set for English and Danish sentences."""
import random

EN_SENTENCES = [
    "I went to the store yesterday.",
    "The cat is sleeping on the sofa.",
    "Please send me the report tomorrow morning.",
    "We are going to the beach this weekend.",
    "My phone is almost out of battery.",
    "Could you pick up some milk on the way home?",
    "The meeting has been moved to Thursday afternoon.",
    "I really enjoyed the movie last night.",
    "Remember to bring your umbrella because it might rain.",
    "She said she would call us when she arrives.",
    "The train leaves from platform four at noon.",
    "I have not seen him since last summer.",
    "Let me know when you are ready to order.",
    "The weather is beautiful today.",
    "Can you help me with this problem?",
    "I forgot my keys at the office.",
    "They are building a new school near the park.",
    "Do you want coffee or tea?",
    "Thanks for the quick reply.",
    "I will be there in about ten minutes.",
    "The book was better than the film.",
    "We need to buy bread and eggs.",
    "He has been working here for five years.",
    "Turn left at the next traffic light.",
    "I think this is a great idea.",
    "Please call me when you get home.",
    "The kids are playing in the garden.",
    "It was nice talking to you today.",
    "I can not believe it is already December.",
    "Let us meet in front of the cinema.",
]

DA_SENTENCES = [
    "Jeg er på vej hjem fra arbejde.",
    "Vi skal mødes klokken syv i aften.",
    "Kan du hente børnene i børnehaven?",
    "Jeg har købt en ny telefon.",
    "Vejret er dejligt i dag.",
    "Hvad laver du i weekenden?",
    "Vi tager toget til København i morgen.",
    "Har du set mine nøgler?",
    "Jeg glemte at købe mælk i dag.",
    "Skal vi spise ude i aften?",
    "Mødet er flyttet til torsdag.",
    "Hun arbejder på et hospital.",
    "Vi bor i et lille hus på landet.",
    "Kan du sende mig adressen?",
    "Jeg synes det er en god ide.",
    "Der er mange mennesker i byen i dag.",
    "Jeg har ikke tid lige nu.",
    "Vi skal have pizza til aftensmad.",
    "Hvornår kommer du hjem?",
    "Tak for hjælpen i dag.",
]

EN_ADJ = {
    'q': 'wa', 'w': 'qeas', 'e': 'wrd', 'r': 'etf', 't': 'ryg', 'y': 'tuh', 'u': 'yij',
    'i': 'uok', 'o': 'ipl', 'p': 'ol', 'a': 'qsz', 's': 'awdx', 'd': 'sefc', 'f': 'drgv',
    'g': 'fthb', 'h': 'gyjn', 'j': 'hukn', 'k': 'jilm', 'l': 'kop', 'z': 'asx', 'x': 'zsdc',
    'c': 'xdfv', 'v': 'cfgb', 'b': 'vghn', 'n': 'bhjm', 'm': 'njk',
}
DA_ADJ = dict(EN_ADJ)
DA_ADJ.update({'å': 'po', 'æ': 'ø', 'ø': 'æl'})

rng = random.Random(20261223)

def mutate(sentence, adj):
    words = sentence.split()
    # pick a word with length >= 4
    idxs = [i for i, w in enumerate(words) if sum(c.isalpha() for c in w) >= 4]
    if not idxs:
        return sentence
    i = rng.choice(idxs)
    w = words[i]
    mode = rng.choice(['adj', 'adj', 'split', 'transpose', 'drop'])
    letters = [j for j, c in enumerate(w) if c.isalpha()]
    j = rng.choice(letters)
    c = w[j].lower()
    if mode == 'adj' and c in adj:
        w = w[:j] + rng.choice(adj[c]) + w[j+1:]
    elif mode == 'split' and len(w) >= 5:
        k = rng.randint(2, len(w) - 2)
        w = w[:k] + ' ' + w[k:]
    elif mode == 'transpose' and j + 1 < len(w) and w[j+1].isalpha():
        w = w[:j] + w[j+1] + w[j] + w[j+2:]
    elif mode == 'drop' and len(w) >= 4:
        w = w[:j] + w[j+1:]
    words[i] = w
    return ' '.join(words)

rows = []
for s in EN_SENTENCES:
    rows.append(('en', mutate(s, EN_ADJ), s))
for s in DA_SENTENCES:
    rows.append(('da', mutate(s, DA_ADJ), s))
# correct sentences should not trigger
for s in EN_SENTENCES[:5]:
    rows.append(('en', s, ''))
for s in DA_SENTENCES[:5]:
    rows.append(('da', s, ''))

with open(__file__.rsplit('/', 1)[0] + '/data/sentence_cases.tsv', 'w', encoding='utf-8') as f:
    f.write('lang\tinput\texpected\n')
    for lang, inp, exp in rows:
        f.write(f'{lang}\t{inp}\t{exp}\n')
print('wrote', len(rows), 'cases')
