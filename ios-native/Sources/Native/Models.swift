import Foundation

struct VideoOwner: Equatable {
  var mid: Int64 = 0
  var name = ""
  var face = ""
  var role = ""
  var follower: Int64 = 0

  init() {}

  init(mid: Int64, name: String, face: String, role: String = "",
       follower: Int64 = 0) {
    self.mid = mid
    self.name = name
    self.face = face
    self.role = role
    self.follower = follower
  }

  init(json: [String: Any]) {
    mid = biibiagentInt64(json["mid"])
    name = biibiagentString(json["name"])
    face = biibiagentHTTPS(biibiagentString(json["face"]))
    role = biibiagentString(json["role"])
    follower = biibiagentInt64(json["follower"])
  }
}

struct VideoItem: Equatable {
  var bvid = ""
  var aid: Int64 = 0
  var cid: Int64 = 0
  var mid: Int64 = 0
  var title = ""
  var pic = ""
  var owner = "UP 主"
  var ownerFace = ""
  var owners: [VideoOwner] = []
  var duration = "00:00"
  var durationSec = 0
  var play: Int64 = 0
  var like: Int64 = 0
  var coin: Int64 = 0
  var favorite: Int64 = 0
  var playText = "0"
  var pubdate: Int64 = 0
  var desc = ""
  var kind = "video"
  var seasonId: Int64 = 0
  var roomId: Int64 = 0
  var epId: Int64 = 0
  var user = ""
  var avatar = ""
  var text = ""
  var time: Int64 = 0
  var meta = ""
  var badge = ""
  var progress: Int64 = 0
  var unread = false
  var online: Int64 = 0
  var area = ""

  init() {}

  init(json: [String: Any]) {
    bvid = biibiagentString(json["bvid"])
    aid = biibiagentInt64(json["aid"])
    cid = biibiagentInt64(json["cid"])
    mid = biibiagentInt64(json["mid"])
    title = biibiagentString(json["title"])
    pic = biibiagentHTTPS(biibiagentString(json["pic"]))
    owner = biibiagentString(json["owner"])
    ownerFace = biibiagentHTTPS(biibiagentString(json["ownerFace"]))
    if let list = json["owners"] as? [[String: Any]] {
      owners = list.map { VideoOwner(json: $0) }.filter { $0.mid > 0 }
    }
    duration = biibiagentString(json["duration"])
    durationSec = biibiagentInt(json["durationSec"])
    play = biibiagentInt64(json["play"])
    like = biibiagentInt64(json["like"])
    if let stat = json["stat"] as? [String: Any] {
      if like == 0 { like = biibiagentInt64(stat["like"]) }
      coin = biibiagentInt64(stat["coin"])
      favorite = biibiagentInt64(stat["favorite"])
    }
    if coin == 0 { coin = biibiagentInt64(json["coin"]) }
    if favorite == 0 { favorite = biibiagentInt64(json["favorite"]) }
    playText = biibiagentString(json["playText"])
    pubdate = biibiagentInt64(json["pubdate"])
    desc = biibiagentString(json["desc"])
    kind = biibiagentString(json["kind"]).isEmpty ? "video" : biibiagentString(json["kind"])
    seasonId = biibiagentInt64(json["seasonId"])
    roomId = biibiagentInt64(json["roomId"])
    epId = biibiagentInt64(json["epId"])
    user = biibiagentString(json["user"])
    avatar = biibiagentHTTPS(biibiagentString(json["avatar"]))
    text = biibiagentString(json["text"])
    time = biibiagentInt64(json["time"])
    meta = biibiagentString(json["meta"])
    badge = biibiagentString(json["badge"])
    progress = biibiagentInt64(json["progress"])
    online = biibiagentInt64(json["online"])
    area = biibiagentString(json["area"])
    if let value = json["unread"] as? Bool {
      unread = value
    } else if let value = json["unread"] as? NSNumber {
      unread = value.boolValue
    }
    if title.isEmpty { title = "视频" }
    if owner.isEmpty { owner = "UP 主" }
    if duration.isEmpty { duration = "00:00" }
    if playText.isEmpty { playText = "0" }
    if owners.isEmpty, mid > 0 || !owner.isEmpty {
      owners = [VideoOwner(mid: mid, name: owner, face: ownerFace)]
    }
  }
}

struct FeedResult {
  var items: [VideoItem] = []
  var page = 1
  var fresh = 1
  var error: String?
}

struct DynamicItem {
  var id = ""
  var commentId = ""
  var commentType = 17
  var kind = ""
  var author = "用户"
  var avatar = ""
  var mid: Int64 = 0
  var time: Int64 = 0
  var text = ""
  var images: [String] = []
  var likes = 0
  var comments = 0
  var video: VideoItem?
  var articleId: Int64 = 0
  var articleTitle = ""
  var articleCover = ""
  var articleSummary = ""
  var linkTitle = ""
  var linkCover = ""
  var linkLabel = ""
  var linkURL = ""
  var shared: DynamicShared?

  init() {}

  init(json: [String: Any]) {
    id = biibiagentString(json["id"])
    commentId = biibiagentString(json["commentId"])
    if commentId.isEmpty { commentId = id }
    let typeValue = biibiagentInt(json["commentType"])
    commentType = typeValue > 0 ? typeValue : 17
    kind = biibiagentString(json["kind"])
    author = biibiagentString(json["author"])
    avatar = biibiagentHTTPS(biibiagentString(json["avatar"]))
    mid = biibiagentInt64(json["mid"])
    time = biibiagentInt64(json["time"])
    text = biibiagentString(json["text"])
    likes = biibiagentInt(json["likes"])
    comments = biibiagentInt(json["comments"])
    if let rows = json["images"] as? [String] {
      images = rows.filter { !$0.isEmpty }
    } else if let rows = json["images"] as? [Any] {
      images = rows.compactMap { biibiagentString($0) }.filter { !$0.isEmpty }
    }
    if let payload = json["video"] as? [String: Any] {
      video = VideoItem(json: payload)
    }
    if let article = json["article"] as? [String: Any] {
      articleId = biibiagentInt64(article["id"])
      articleTitle = biibiagentString(article["title"])
      articleCover = biibiagentHTTPS(biibiagentString(article["cover"]))
      articleSummary = biibiagentString(article["summary"])
    }
    if let link = json["link"] as? [String: Any] {
      linkTitle = biibiagentString(link["title"])
      linkCover = biibiagentHTTPS(biibiagentString(link["cover"]))
      linkLabel = biibiagentString(link["label"])
      linkURL = biibiagentString(link["url"])
    }
    if let payload = json["shared"] as? [String: Any] {
      shared = DynamicShared(json: payload)
    }
    if author.isEmpty { author = "用户" }
  }
}

struct DynamicShared {
  var kind = ""
  var author = "用户"
  var avatar = ""
  var mid: Int64 = 0
  var text = ""
  var images: [String] = []
  var video: VideoItem?
  var articleId: Int64 = 0
  var articleTitle = ""
  var articleCover = ""
  var articleSummary = ""
  var linkTitle = ""
  var linkCover = ""
  var linkLabel = ""
  var linkURL = ""

  init(json: [String: Any]) {
    kind = biibiagentString(json["kind"])
    author = biibiagentString(json["author"])
    avatar = biibiagentHTTPS(biibiagentString(json["avatar"]))
    mid = biibiagentInt64(json["mid"])
    text = biibiagentString(json["text"])
    if let rows = json["images"] as? [String] {
      images = rows.filter { !$0.isEmpty }
    } else if let rows = json["images"] as? [Any] {
      images = rows.compactMap { biibiagentString($0) }.filter { !$0.isEmpty }
    }
    if let payload = json["video"] as? [String: Any] {
      video = VideoItem(json: payload)
    }
    if let article = json["article"] as? [String: Any] {
      articleId = biibiagentInt64(article["id"])
      articleTitle = biibiagentString(article["title"])
      articleCover = biibiagentHTTPS(biibiagentString(article["cover"]))
      articleSummary = biibiagentString(article["summary"])
    }
    if let link = json["link"] as? [String: Any] {
      linkTitle = biibiagentString(link["title"])
      linkCover = biibiagentHTTPS(biibiagentString(link["cover"]))
      linkLabel = biibiagentString(link["label"])
      linkURL = biibiagentString(link["url"])
    }
    if author.isEmpty { author = "用户" }
  }
}

struct PlaySource {
  var url = ""
  var backup = ""
  var backups: [String] = []
  var audio = ""
  var audioBackup = ""
  var audioBackups: [String] = []
  var quality = 0
  var qualityLabel = ""
  var bitrate: Double = 0
  var cid: Int64 = 0
  var availableQn: [Int] = []
}

struct VideoPage: Equatable {
  var cid: Int64 = 0
  var page = 1
  var title = ""
  var duration = 0
}

/// A low-resolution stream that is already playing in the feed preview, handed
/// to the player so it can start from the same frame while the full-quality
/// stream is fetched and preloaded.
struct PreviewHandoff {
  var url = ""
  var backup = ""
  var backups: [String] = []
  var audio = ""
  var audioBackup = ""
  var audioBackups: [String] = []
  var seconds: Double = 0
  var duration: Double = 0
  var quality = 0
  var qualityLabel = ""
  var bitrate: Double = 0
  var engine: VideoEngine?
  var cid: Int64 = 0
  var fromImmersive = false
  var availableQn: [Int] = []
}

struct FavoriteFolder {
  var id: Int64 = 0
  var title = ""
  var count = 0
  var faved = false
}

struct SearchUser {
  var mid: Int64 = 0
  var name = ""
  var face = ""
  var fans = ""
}

struct SearchBangumi {
  var seasonId: Int64 = 0
  var title = ""
  var cover = ""
  var subtitle = ""
}

enum SearchEntry {
  case video(VideoItem)
  case user(SearchUser)
  case bangumi(SearchBangumi)
}

enum SearchType: String, CaseIterable {
  case all = "video"
  case bangumi = "media_bangumi"
  case user = "bili_user"

  var title: String {
    switch self {
    case .all: return "综合"
    case .bangumi: return "番剧"
    case .user: return "用户"
    }
  }
}

struct AccountInfo {
  var loggedIn = false
  var name = ""
  var face = ""
  var mid: Int64 = 0
  var level = 0
  var vip = false
  var sign = ""
  var follower: Int64 = 0
}

struct CommentItem {
  var rpid: Int64 = 0
  var name = ""
  var face = ""
  var message = ""
  var likes = 0
  var time = 0
  var replies = 0
  var location = ""
  var emotes: [String: String] = [:]
  var images: [String] = []
  /// Width / height for each entry in `images`, used to keep the comment
  /// picture flow at a fixed height without forcing full-width tiles.
  var imageRatios: [Double] = []
}

struct LiveSource {
  var url = ""
  var title = ""
  var owner = ""
  var format = ""
}

struct DanmakuItem {
  var time: Double = 0
  var text = ""
  var color: UInt32 = 0xFFFFFF
  var mode = 1
}

struct SeasonResult {
  var title = ""
  var cover = ""
  var evaluate = ""
  var episodes: [VideoItem] = []
}

struct MemberTask {
  var label = ""
  var detail = ""
  var done = false
  var reward = 0
}

struct MemberLog {
  var delta = 0
  var reason = ""
  var time = ""
}

struct MemberInfo {
  var vip = false
  var vipType = 0
  var vipDue: Int64 = 0
  var tasks: [MemberTask] = []
  var log: [MemberLog] = []
}

struct LiveMessage {
  var user = ""
  var text = ""
  var time = ""
}

enum NativeError: LocalizedError {
  case message(String)
  case cancelled

  var errorDescription: String? {
    switch self {
    case .message(let value): return value
    case .cancelled: return "已取消"
    }
  }
}

func nativeJSON(_ data: Data) -> [String: Any]? {
  guard let object = try? JSONSerialization.jsonObject(with: data) else { return nil }
  return object as? [String: Any]
}

func nativeItems(_ json: [String: Any]) -> [VideoItem] {
  guard let rows = json["items"] as? [[String: Any]] else { return [] }
  return rows.map { VideoItem(json: $0) }
}
