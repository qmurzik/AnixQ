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

function mergeRates(previous, incoming) {
    const rows = new Map(previous.map(row=>[row.title.key,row]))
    for (const row of incoming) rows.set(row.title.key,row)
    return Array.from(rows.values())
}

function filterShiki(rows, status, query, order) {
    const match=searchText(query)
    const result=rows.filter(row=>(!status || row.status===status) &&
        (!match || [row.title.name,row.title.original].some(name=>searchText(name).includes(match))))
    if(order==="title") return result.sort((a,b)=>a.title.name.localeCompare(b.title.name))
    if(order==="score") return result.sort((a,b)=>(b.score || 0)-(a.score || 0))
    if(order==="progress") return result.sort((a,b)=>b.watched/Math.max(1,b.total)-a.watched/Math.max(1,a.total))
    return result
}

function publicTitle(value) {
    const text=String(value || "").trim()
    const shiki=/^https?:\/\/(?:shikimori\.io|shikimori\.one)\/animes\/[a-z]?(\d+)(?:-[^/?#\s]+)?(?:[/?#].*)?$/i.exec(text)
    if(shiki && Number(shiki[1])>0) return {source:"shiki",id:Number(shiki[1]),slug:shiki[1]}
    const anime=/^https?:\/\/(?:anilib\.me|animelib\.me)\/(?:ru\/)?anime\/(\d+--[a-z0-9_-]+)(?:[/?#].*)?$/i.exec(text)
    if(anime && Number(anime[1].split("--")[0])>0) return {source:"animelib",id:Number(anime[1].split("--")[0]),slug:anime[1]}
    return null
}

function readSession(value) {
    try {
        const session = JSON.parse(value)
        if (!session || session.version !== 1 || !["home","catalog","search","library","shiki"].includes(session.tab)) return null
        const safePosition = number => typeof number === "number" && Number.isFinite(number) ? Math.max(0,number) : 0
        session.browseY = safePosition(session.browseY)
        session.detailY = safePosition(session.detailY)
        if (session.video) {
            session.video.position = safePosition(session.video.position)
            if (session.video.file && !/^file:\/\//i.test(session.video.file)) session.video=null
        }
        return session
    } catch (_) {
        return null
    }
}
