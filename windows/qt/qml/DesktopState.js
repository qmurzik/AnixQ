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

function libraryItems(items, query, status) {
    const match = searchText(query)
    return items.filter(entry => (!status || entry.status === status) &&
        (!match || [entry.title.name, entry.title.original].some(name => searchText(name).includes(match))))
}

function episodeItems(episodes, unwatched, reversed) {
    const result = episodes.map((episode, index) => ({episode: episode, index: index}))
        .filter(row => !unwatched || !row.episode.finished)
    return reversed ? result.reverse() : result
}
