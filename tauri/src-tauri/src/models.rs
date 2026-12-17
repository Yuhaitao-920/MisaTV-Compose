//! 数据模型：对齐 Kotlin 版 AppState.kt / LiveData.kt / NavRoute.kt 的序列化结构。
use serde::{Deserialize, Serialize};

/// 站点配置（字段与上游订阅 JSON 对齐）。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Site {
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub api: String,
    /// ext 可能是字符串或对象，统一按字符串存储（对齐 ExtAsStringSerializer）。
    #[serde(default)]
    pub ext: serde_json::Value,
    #[serde(default)]
    pub searchable: i32,
    #[serde(default)]
    pub jar: String,
    #[serde(default)]
    pub spider: String,
}

impl Site {
    pub fn display_name(&self) -> &str {
        if self.name.is_empty() { &self.key } else { &self.name }
    }

    /// 蜘蛛类全名：csp_Xxx → com.github.catvod.spider.Xxx（对齐上游 _className）。
    pub fn class_name(&self) -> String {
        let a = self.api.split('?').next().unwrap_or("").trim();
        if let Some(rest) = a.strip_prefix("csp_") {
            return format!("com.github.catvod.spider.{}", rest);
        }
        if a.contains('.') {
            return a.to_string();
        }
        format!("com.github.catvod.spider.{}", a)
    }
}

/// 订阅包裹层（兼容 {"sites":[...]} / {"list":[...]} 等格式）。
#[derive(Debug, Clone, Default, Deserialize)]
pub struct SubscriptionWrapper {
    #[serde(default)]
    pub sites: Vec<Site>,
    #[serde(default)]
    pub list: Vec<Site>,
    #[serde(default)]
    pub sources: Vec<Site>,
    #[serde(default)]
    pub site: Vec<Site>,
    #[serde(default)]
    pub spider: String,
}

/// 剧集条目。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Episode {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub flag: String,
    #[serde(default)]
    pub headers: std::collections::HashMap<String, String>,
}

/// 视频条目（对齐 Android Vod / 上游 VodItem）。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Vod {
    #[serde(default, alias = "vod_id")]
    pub id: String,
    #[serde(default, alias = "vod_name")]
    pub name: String,
    #[serde(default, alias = "vod_pic")]
    pub pic: String,
    #[serde(default, alias = "vod_remarks")]
    pub remarks: String,
    #[serde(default, alias = "vod_play_from")]
    pub play_from: String,
    #[serde(default, alias = "vod_play_url")]
    pub play_url: String,
    #[serde(default, alias = "vod_type")]
    pub vod_type: String,
    #[serde(default, alias = "vod_year")]
    pub year: String,
    #[serde(default, alias = "vod_area")]
    pub area: String,
    #[serde(default, alias = "vod_actor")]
    pub actor: String,
    #[serde(default, alias = "vod_director")]
    pub director: String,
    #[serde(default, alias = "vod_content")]
    pub description: String,
    #[serde(default, alias = "type_id")]
    pub category_id: String,
    #[serde(default, alias = "vod_tag")]
    pub vod_tag: String,
    #[serde(default)]
    pub episodes: Vec<Episode>,
    #[serde(default)]
    pub is_folder: bool,
    #[serde(default)]
    pub action: String,
}

/// 分类结果（对齐上游 `{"class":[...],"list":[...]}`）。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct CategoryResult {
    #[serde(default, alias = "class")]
    pub categories: Vec<Category>,
    #[serde(default)]
    pub list: Vec<Vod>,
    #[serde(default)]
    pub page: i32,
    #[serde(default)]
    pub pagecount: i32,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Category {
    #[serde(default, alias = "type_id")]
    pub type_id: String,
    #[serde(default, alias = "type_name")]
    pub type_name: String,
}

/// 直播频道。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiveChannel {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub group: String,
    #[serde(default)]
    pub logo: String,
    #[serde(default)]
    pub epg: String,
    #[serde(default)]
    pub ua: String,
    #[serde(default)]
    pub referer: String,
    #[serde(default)]
    pub header: std::collections::HashMap<String, String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct LiveSource {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub api: String,
    #[serde(default)]
    pub ua: String,
    #[serde(default)]
    pub epg: String,
    #[serde(default)]
    pub logo: String,
}
