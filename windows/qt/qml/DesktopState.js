.pragma library

function mergeTitles(previous, incoming) {
    const seen = new Set(previous.map(title => title.key))
    const result = previous.slice()
    for (const title of incoming) {
        if (!seen.has(title.key)) {
            seen.add(title.key)
            result.push(title)
        }
    }
    return result
}

function readSearchHistory(value) {
    try {
        const entries=JSON.parse(value)
        return Array.isArray(entries) ? entries.filter(entry => typeof entry === "string").slice(0,8) : []
    } catch (error) {
        return []
    }
}

function recentQueries(previous, value) {
    const query = value.trim()
    return query.length < 2 ? previous : [query].concat(previous.filter(
        entry => entry.toLocaleLowerCase() !== query.toLocaleLowerCase())).slice(0, 8)
}

function searchText(value) {
    return String(value || "").trim().toLocaleLowerCase().replace(/ё/g, "е")
}

function libraryItems(items, query, status, order) {
    const match = searchText(query)
    const result = items.filter(entry => (!status || entry.status === status) &&
        (!match || [entry.title.name, entry.title.original].some(name => searchText(name).includes(match))))
    return result.sort(order === "title"
        ? (a,b) => searchText(a.title.name).localeCompare(searchText(b.title.name))
        : (a,b) => (b.at || 0)-(a.at || 0))
}

function episodeItems(episodes, unwatched, reversed, query) {
    const match=searchText(query)
    const result = episodes.map((episode, index) => ({episode: episode, index: index}))
        .filter(row => (!unwatched || !row.episode.finished) &&
            (!match || [row.episode.number,row.episode.name].some(value=>searchText(value).includes(match))))
    return reversed ? result.reverse() : result
}

function preferredTitles(previous, incoming, providers) {
    const order = new Map(providers.map((provider,index) => [provider,index]))
    const result = previous.slice()
    const keys = new Map(result.map((title,index) => [title.key,index]))
    for (const title of incoming) {
        const index=keys.get(title.key)
        if (index===undefined) {
            keys.set(title.key,result.length)
            result.push(title)
        } else if ((order.get(title.source) ?? Infinity) < (order.get(result[index].source) ?? Infinity)) {
            result[index]=title
        }
    }
    return result
}

function searchSuggestions(history, text) {
    const query=searchText(text)
    return history.filter(value=>!query || (searchText(value)!==query && searchText(value).includes(query))).slice(0,5)
}
