#include "json.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>

namespace dc {

namespace {

void Utf8Append(std::string& out, unsigned int cp) {
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

int HexDigit(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
}

class Parser {
   public:
    explicit Parser(const std::string& text) : s_(text) {}

    bool ParseValue(Json* out, int depth) {
        if (depth > 64) return false;
        SkipSpace();
        if (pos_ >= s_.size()) return false;
        char c = s_[pos_];
        if (c == '{') return ParseObject(out, depth);
        if (c == '[') return ParseArray(out, depth);
        if (c == '"') {
            std::string v;
            if (!ParseString(&v)) return false;
            *out = Json(v);
            return true;
        }
        if (c == 't' && Match("true")) {
            *out = Json(true);
            return true;
        }
        if (c == 'f' && Match("false")) {
            *out = Json(false);
            return true;
        }
        if (c == 'n' && Match("null")) {
            *out = Json();
            return true;
        }
        return ParseNumber(out);
    }

    void SkipSpace() {
        while (pos_ < s_.size()) {
            char c = s_[pos_];
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos_++;
            } else {
                break;
            }
        }
    }

    size_t pos() const { return pos_; }

   private:
    bool Match(const char* word) {
        size_t n = strlen(word);
        if (s_.compare(pos_, n, word) != 0) return false;
        pos_ += n;
        return true;
    }

    bool ParseNumber(Json* out) {
        size_t start = pos_;
        if (pos_ < s_.size() && (s_[pos_] == '-' || s_[pos_] == '+')) pos_++;
        bool digits = false, dot = false, exp = false;
        while (pos_ < s_.size()) {
            char c = s_[pos_];
            if (c >= '0' && c <= '9') {
                digits = true;
                pos_++;
            } else if (c == '.' && !dot && !exp) {
                dot = true;
                pos_++;
            } else if ((c == 'e' || c == 'E') && !exp && digits) {
                exp = true;
                pos_++;
                if (pos_ < s_.size() && (s_[pos_] == '-' || s_[pos_] == '+')) pos_++;
            } else {
                break;
            }
        }
        if (!digits) return false;
        std::string text = s_.substr(start, pos_ - start);
        char* end = nullptr;
        double v = strtod(text.c_str(), &end);
        if (!end || *end) return false;
        *out = Json(v);
        return true;
    }

    bool ParseString(std::string* out) {
        if (pos_ >= s_.size() || s_[pos_] != '"') return false;
        pos_++;
        out->clear();
        while (pos_ < s_.size()) {
            unsigned char c = static_cast<unsigned char>(s_[pos_]);
            if (c == '"') {
                pos_++;
                return true;
            }
            if (c == '\\') {
                pos_++;
                if (pos_ >= s_.size()) return false;
                char e = s_[pos_++];
                switch (e) {
                    case '"': out->push_back('"'); break;
                    case '\\': out->push_back('\\'); break;
                    case '/': out->push_back('/'); break;
                    case 'b': out->push_back('\b'); break;
                    case 'f': out->push_back('\f'); break;
                    case 'n': out->push_back('\n'); break;
                    case 'r': out->push_back('\r'); break;
                    case 't': out->push_back('\t'); break;
                    case 'u': {
                        if (pos_ + 4 > s_.size()) return false;
                        unsigned int cp = 0;
                        for (int i = 0; i < 4; i++) {
                            int d = HexDigit(s_[pos_ + static_cast<size_t>(i)]);
                            if (d < 0) return false;
                            cp = cp * 16 + static_cast<unsigned int>(d);
                        }
                        pos_ += 4;
                        // 서로 다른 두 글자(이모지) — 짝이 맞으면 하나로 합친다
                        if (cp >= 0xD800 && cp <= 0xDBFF && pos_ + 6 <= s_.size() && s_[pos_] == '\\' &&
                            s_[pos_ + 1] == 'u') {
                            unsigned int lo = 0;
                            bool ok = true;
                            for (int i = 0; i < 4; i++) {
                                int d = HexDigit(s_[pos_ + 2 + static_cast<size_t>(i)]);
                                if (d < 0) {
                                    ok = false;
                                    break;
                                }
                                lo = lo * 16 + static_cast<unsigned int>(d);
                            }
                            if (ok && lo >= 0xDC00 && lo <= 0xDFFF) {
                                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                                pos_ += 6;
                            }
                        }
                        Utf8Append(*out, cp);
                        break;
                    }
                    default: return false;
                }
                continue;
            }
            out->push_back(static_cast<char>(c));
            pos_++;
        }
        return false;
    }

    bool ParseArray(Json* out, int depth) {
        pos_++;   // [
        Json arr = Json::Array();
        SkipSpace();
        if (pos_ < s_.size() && s_[pos_] == ']') {
            pos_++;
            *out = arr;
            return true;
        }
        while (true) {
            Json v;
            if (!ParseValue(&v, depth + 1)) return false;
            arr.push(v);
            SkipSpace();
            if (pos_ >= s_.size()) return false;
            if (s_[pos_] == ',') {
                pos_++;
                continue;
            }
            if (s_[pos_] == ']') {
                pos_++;
                *out = arr;
                return true;
            }
            return false;
        }
    }

    bool ParseObject(Json* out, int depth) {
        pos_++;   // {
        Json obj = Json::Object();
        SkipSpace();
        if (pos_ < s_.size() && s_[pos_] == '}') {
            pos_++;
            *out = obj;
            return true;
        }
        while (true) {
            SkipSpace();
            std::string key;
            if (!ParseString(&key)) return false;
            SkipSpace();
            if (pos_ >= s_.size() || s_[pos_] != ':') return false;
            pos_++;
            Json v;
            if (!ParseValue(&v, depth + 1)) return false;
            obj.set(key, v);
            SkipSpace();
            if (pos_ >= s_.size()) return false;
            if (s_[pos_] == ',') {
                pos_++;
                continue;
            }
            if (s_[pos_] == '}') {
                pos_++;
                *out = obj;
                return true;
            }
            return false;
        }
    }

    const std::string& s_;
    size_t pos_ = 0;
};

void DumpTo(const Json& j, std::string* out) {
    switch (j.type()) {
        case Json::Type::Null:
            out->append("null");
            break;
        case Json::Type::Bool:
            out->append(j.asBool() ? "true" : "false");
            break;
        case Json::Type::Number: {
            char buf[40];
            double v = j.asNumber();
            if (v == std::floor(v) && std::fabs(v) < 1e15) {
                snprintf(buf, sizeof(buf), "%lld", static_cast<long long>(v));
            } else {
                snprintf(buf, sizeof(buf), "%.10g", v);
            }
            out->append(buf);
            break;
        }
        case Json::Type::String:
            out->push_back('"');
            out->append(JsonEscape(j.asString()));
            out->push_back('"');
            break;
        case Json::Type::Array: {
            out->push_back('[');
            const auto& items = j.items();
            for (size_t i = 0; i < items.size(); i++) {
                if (i) out->push_back(',');
                DumpTo(items[i], out);
            }
            out->push_back(']');
            break;
        }
        case Json::Type::Object: {
            out->push_back('{');
            const auto& members = j.members();
            for (size_t i = 0; i < members.size(); i++) {
                if (i) out->push_back(',');
                out->push_back('"');
                out->append(JsonEscape(members[i].first));
                out->append("\":");
                DumpTo(members[i].second, out);
            }
            out->push_back('}');
            break;
        }
    }
}

}  // namespace

std::string JsonEscape(const std::string& utf8) {
    std::string out;
    out.reserve(utf8.size() + 8);
    for (size_t i = 0; i < utf8.size(); i++) {
        unsigned char c = static_cast<unsigned char>(utf8[i]);
        switch (c) {
            case '"': out.append("\\\""); break;
            case '\\': out.append("\\\\"); break;
            case '\n': out.append("\\n"); break;
            case '\r': out.append("\\r"); break;
            case '\t': out.append("\\t"); break;
            case '\b': out.append("\\b"); break;
            case '\f': out.append("\\f"); break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out.append(buf);
                } else {
                    out.push_back(static_cast<char>(c));   // UTF-8 은 그대로(서버도 UTF-8)
                }
                break;
        }
    }
    return out;
}

std::string JsonUnescape(const std::string& raw) {
    bool ok = false;
    Json j = Json::Parse("\"" + raw + "\"", &ok);
    return ok ? j.asString() : raw;
}

Json Json::Parse(const std::string& text, bool* ok) {
    Parser p(text);
    Json out;
    bool good = p.ParseValue(&out, 0);
    if (good) {
        p.SkipSpace();
        if (p.pos() != text.size()) {
            // 뒤에 남은 쓰레기(개행·BOM 등)는 허용하되, 값이 깨졌으면 실패로 본다.
            const char* rest = text.c_str() + p.pos();
            while (*rest == ' ' || *rest == '\n' || *rest == '\r' || *rest == '\t') rest++;
            if (*rest != 0) good = false;
        }
    }
    if (ok) *ok = good;
    return good ? out : Json();
}

std::string Json::dump() const {
    std::string out;
    DumpTo(*this, &out);
    return out;
}

}  // namespace dc
