package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.RouteDispatcher
import com.github.mytv.box.media.TestHttp
import com.github.mytv.box.media.TestHttp.json
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest

/** 一个假的 TMDB：几部固定的片子，按路径和参数回 JSON（字段取自真实接口的形状）。 */
object TmdbFixtures {

    fun dispatcher(): RouteDispatcher = RouteDispatcher(::route)

    fun route(r: RecordedRequest): MockResponse? {
        val path = r.url.encodedPath.removePrefix("/3")
        val lang = r.url.queryParameter("language") ?: "zh-CN"
        val query = r.url.queryParameter("query").orEmpty()
        val zh = lang.startsWith("zh")
        if (r.url.queryParameter("api_key") == "bad") {
            return json("""{"status_code":7,"status_message":"Invalid API key: You must be granted a valid key.","success":false}""", 401)
        }
        return when {
            path == "/configuration" -> json("""{"images":{"base_url":"http://image.tmdb.org/t/p/"}}""")
            path == "/search/movie" -> json(page(searchMovies(query, r.url.queryParameter("year")?.toIntOrNull())))
            path == "/search/tv" -> json(page(if (TmdbMatcher.normalize(query) in setOf("breakingbad", "绝命毒师")) listOf(BREAKING_BAD_SEARCH) else emptyList()))
            path == "/trending/movie/week" -> json(page(listOf(MATRIX_SEARCH, DUNE_2021)))
            path == "/trending/tv/day" -> json(page(listOf(BREAKING_BAD_SEARCH)))
            path == "/discover/movie" -> json(page(listOf(MATRIX_SEARCH, DUNE_2021)))
            path == "/tv/on_the_air" -> json(page(listOf(BREAKING_BAD_SEARCH)))
            path == "/movie/top_rated" -> json(page(listOf(MATRIX_SEARCH)))
            path == "/genre/movie/list" -> json("""{"genres":[{"id":9648,"name":"悬疑"},{"id":878,"name":"科幻"},{"id":16,"name":"动画"}]}""")
            path == "/movie/603" -> json(if (zh) MATRIX_ZH else MATRIX_EN)
            path == "/movie/438631" -> json("""{"id":438631,"title":"沙丘","original_title":"Dune","overview":"贵族之子保罗……","release_date":"2021-09-15","runtime":155,"vote_average":7.8,"vote_count":12000,"genres":[{"id":878,"name":"科幻"}],"poster_path":"/dune.jpg"}""")
            path == "/movie/51533" -> json("""{"id":51533,"title":"让子弹飞","original_title":"让子弹飞","overview":"TMDB 简介","release_date":"2010-12-16"}""")
            path == "/tv/1396" -> json(BREAKING_BAD)
            path == "/tv/1396/season/1" -> json(if (zh) SEASON1_ZH else SEASON1_EN)
            path.startsWith("/find/tt0133093") -> json("""{"movie_results":[{"id":603,"title":"黑客帝国","release_date":"1999-03-30"}],"tv_results":[]}""")
            else -> json("""{"status_code":34,"status_message":"The resource you requested could not be found.","success":false}""", 404)
        }
    }

    private fun searchMovies(query: String, year: Int?): List<String> = when (TmdbMatcher.normalize(query)) {
        "matrix", "黑客帝国" -> listOf(MATRIX_SEARCH, MATRIX2_SEARCH)
        "dune", "沙丘" -> listOf(DUNE_2021, DUNE_1984).filter { year == null || it.contains("\"$year-") }
        else -> emptyList()
    }

    private fun page(results: List<String>) = """{"page":1,"results":[${results.joinToString(",")}],"total_pages":1,"total_results":${results.size}}"""

    const val MATRIX_SEARCH = """{"adult":false,"backdrop_path":"/bg.jpg","genre_ids":[28,878],"id":603,"original_language":"en","original_title":"The Matrix","overview":"","popularity":80.5,"poster_path":"/matrix.jpg","release_date":"1999-03-30","title":"黑客帝国","video":false,"vote_average":8.2,"vote_count":25000}"""
    const val MATRIX2_SEARCH = """{"id":604,"original_title":"The Matrix Reloaded","title":"黑客帝国2：重装上阵","release_date":"2003-05-15","popularity":40.0,"vote_count":10000}"""
    const val DUNE_2021 = """{"id":438631,"original_title":"Dune","title":"沙丘","release_date":"2021-09-15","popularity":100.0,"vote_count":12000}"""
    const val DUNE_1984 = """{"id":841,"original_title":"Dune","title":"沙丘","release_date":"1984-12-14","popularity":30.0,"vote_count":3000}"""
    const val BREAKING_BAD_SEARCH = """{"id":1396,"name":"绝命毒师","original_name":"Breaking Bad","first_air_date":"2008-01-20","popularity":300.0,"vote_count":15000,"origin_country":["US"]}"""

    /** 中文简介为空，要用英文补。 */
    const val MATRIX_ZH = """{"id":603,"title":"黑客帝国","original_title":"The Matrix","overview":"","tagline":"","release_date":"1999-03-30","runtime":136,
        "genres":[{"id":28,"name":"动作"},{"id":878,"name":"科幻"}],"production_countries":[{"iso_3166_1":"US","name":"美国"}],
        "production_companies":[{"id":79,"name":"Village Roadshow Pictures"}],"vote_average":8.2,"vote_count":25000,"poster_path":"/matrix.jpg","backdrop_path":"/bg.jpg",
        "imdb_id":"tt0133093","belongs_to_collection":{"id":2344,"name":"黑客帝国（系列）"},
        "credits":{"cast":[{"id":6384,"name":"Keanu Reeves","character":"Neo","order":0,"profile_path":"/keanu.jpg"},{"id":2975,"name":"Laurence Fishburne","character":"Morpheus","order":1}],
                   "crew":[{"id":9339,"name":"Lana Wachowski","job":"Director","department":"Directing"},{"id":9340,"name":"Lilly Wachowski","job":"Writer","department":"Writing"}]},
        "images":{"posters":[],"backdrops":[],"logos":[{"file_path":"/logo-en.png","iso_639_1":"en","vote_average":5.0},{"file_path":"/logo-zh.png","iso_639_1":"zh","vote_average":3.0}]},
        "external_ids":{"imdb_id":"tt0133093"},
        "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"R","type":3}]}]}}"""
    const val MATRIX_EN = """{"id":603,"title":"The Matrix","overview":"Set in the 22nd century, The Matrix tells the story of a computer hacker.","tagline":"Welcome to the Real World."}"""

    const val BREAKING_BAD = """{"id":1396,"name":"绝命毒师","original_name":"Breaking Bad","overview":"高中化学老师沃尔特……","first_air_date":"2008-01-20","last_air_date":"2013-09-29",
        "status":"Ended","number_of_seasons":5,"number_of_episodes":62,"genres":[{"id":18,"name":"剧情"}],"networks":[{"id":174,"name":"AMC"}],"origin_country":["US"],
        "seasons":[{"season_number":0,"episode_count":9,"name":"特别篇"},{"season_number":1,"episode_count":7,"name":"第 1 季","poster_path":"/s1.jpg"},{"season_number":2,"episode_count":13,"name":"第 2 季"}],
        "vote_average":8.9,"vote_count":15000,"poster_path":"/bb.jpg","backdrop_path":"/bbbg.jpg",
        "credits":{"cast":[{"id":17419,"name":"Bryan Cranston","character":"Walter White","order":0}]},
        "external_ids":{"imdb_id":"tt0903747","tvdb_id":81189},"content_ratings":{"results":[{"iso_3166_1":"US","rating":"TV-MA"}]}}"""

    /** 第 1 集没翻译：占位名 + 空简介。 */
    const val SEASON1_ZH = """{"id":3572,"season_number":1,"name":"第 1 季","overview":"","air_date":"2008-01-20","poster_path":"/s1.jpg","episodes":[
        {"id":62085,"episode_number":1,"season_number":1,"name":"第 1 集","overview":"","air_date":"2008-01-20","runtime":58,"still_path":"/e1.jpg","vote_average":8.3},
        {"id":62086,"episode_number":2,"season_number":1,"name":"猫在袋中","overview":"沃尔特和杰西处理尸体。","air_date":"2008-01-27","runtime":48},
        {"id":62087,"episode_number":3,"season_number":1,"name":"……而袋在河中","overview":"沃尔特陷入两难。","air_date":"2008-02-10","runtime":48,
         "crew":[{"id":1,"name":"Adam Bernstein","job":"Director","department":"Directing"}],"guest_stars":[{"id":2,"name":"Max Arciniega","character":"Krazy-8","order":0}]}]}"""
    const val SEASON1_EN = """{"id":3572,"season_number":1,"name":"Season 1","overview":"High school chemistry teacher Walter White...","episodes":[
        {"id":62085,"episode_number":1,"season_number":1,"name":"Pilot","overview":"Walter White, a struggling chemistry teacher, is diagnosed with cancer."},
        {"id":62086,"episode_number":2,"season_number":1,"name":"Cat's in the Bag...","overview":"Walt and Jesse attempt to dispose of the bodies."},
        {"id":62087,"episode_number":3,"season_number":1,"name":"...And the Bag's in the River","overview":"Walter fights with Jesse."}]}"""

    fun notFound(): MockResponse = TestHttp.status(404)
}
