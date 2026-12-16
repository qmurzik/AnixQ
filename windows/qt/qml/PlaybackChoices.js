.pragma library

function sameBalancer(a, b) {
    return !!a && !!b && a.source === b.source && a.balancer === b.balancer
}

function sameVoice(a, b) {
    return sameBalancer(a, b) && a.dub === b.dub
}

function nextCandidate(choices, attempted, preferred, dub, source) {
    let candidate = null
    let best = -1
    for (const choice of choices) {
        if (attempted.some(item => item.index === choice.index && sameVoice(item, choice))) continue
        const score = (sameVoice(choice, preferred) ? 128 : sameBalancer(choice, preferred) && !attempted.some(item => sameBalancer(item, choice)) ? 64 : 0)
            + (!attempted.some(item => sameBalancer(item, choice)) ? 32 : 0)
            + (!attempted.some(item => item.source === choice.source) ? 12 : 0)
            + (dub && choice.dub === dub ? 16 : 0)
            + (choice.source === source ? 8 : 0)
            + (choice.direct ? 4 : 0)
        if (score > best) {
            candidate = choice
            best = score
        }
    }
    return candidate
}

function selectedVoice(choices, source, balancer, dub) {
    const matches = choices.filter(choice => choice.source === source && choice.balancer === balancer)
    return matches.find(choice => choice.dub === dub) || matches[0]
}
