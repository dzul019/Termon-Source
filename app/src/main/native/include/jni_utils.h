#ifndef JNI_UTILS_H
#define JNI_UTILS_H

#include <jni.h>
#include <cstdint>
#include <cstdio>
#include <string>

namespace jni_utils {

inline std::string sanitizeModifiedUtf8(const std::string& input) {
    std::string out;
    out.reserve(input.size());
    size_t i = 0;
    const size_t n = input.size();
    while (i < n) {
        unsigned char c = static_cast<unsigned char>(input[i]);
        if (c == 0x00) {
            i++;
        } else if (c < 0x80) {
            out.push_back(static_cast<char>(c));
            i++;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n) {
            unsigned char c1 = static_cast<unsigned char>(input[i + 1]);
            if ((c1 & 0xC0) == 0x80 && c >= 0xC2) {
                out.push_back(static_cast<char>(c));
                out.push_back(static_cast<char>(c1));
                i += 2;
            } else {
                out.push_back('?');
                i++;
            }
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n) {
            unsigned char c1 = static_cast<unsigned char>(input[i + 1]);
            unsigned char c2 = static_cast<unsigned char>(input[i + 2]);
            if ((c1 & 0xC0) == 0x80 && (c2 & 0xC0) == 0x80) {
                uint32_t cp = ((static_cast<uint32_t>(c) & 0x0F) << 12) |
                              ((static_cast<uint32_t>(c1) & 0x3F) << 6) |
                              (static_cast<uint32_t>(c2) & 0x3F);
                if (cp >= 0x800 && (cp < 0xD800 || cp > 0xDFFF)) {
                    out.push_back(static_cast<char>(c));
                    out.push_back(static_cast<char>(c1));
                    out.push_back(static_cast<char>(c2));
                    i += 3;
                } else {
                    out.push_back('?');
                    i++;
                }
            } else {
                out.push_back('?');
                i++;
            }
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n) {
            unsigned char c1 = static_cast<unsigned char>(input[i + 1]);
            unsigned char c2 = static_cast<unsigned char>(input[i + 2]);
            unsigned char c3 = static_cast<unsigned char>(input[i + 3]);
            if ((c1 & 0xC0) == 0x80 && (c2 & 0xC0) == 0x80 && (c3 & 0xC0) == 0x80) {
                uint32_t cp = ((static_cast<uint32_t>(c) & 0x07) << 18) |
                              ((static_cast<uint32_t>(c1) & 0x3F) << 12) |
                              ((static_cast<uint32_t>(c2) & 0x3F) << 6) |
                              (static_cast<uint32_t>(c3) & 0x3F);
                if (cp >= 0x10000 && cp <= 0x10FFFF) {
                    uint32_t v = cp - 0x10000;
                    uint32_t hi = 0xD800 | (v >> 10);
                    uint32_t lo = 0xDC00 | (v & 0x3FF);
                    out.push_back(static_cast<char>(0xE0 | ((hi >> 12) & 0x0F)));
                    out.push_back(static_cast<char>(0x80 | ((hi >> 6) & 0x3F)));
                    out.push_back(static_cast<char>(0x80 | (hi & 0x3F)));
                    out.push_back(static_cast<char>(0xE0 | ((lo >> 12) & 0x0F)));
                    out.push_back(static_cast<char>(0x80 | ((lo >> 6) & 0x3F)));
                    out.push_back(static_cast<char>(0x80 | (lo & 0x3F)));
                    i += 4;
                } else {
                    out.push_back('?');
                    i++;
                }
            } else {
                out.push_back('?');
                i++;
            }
        } else {
            out.push_back('?');
            i++;
        }
    }
    return out;
}

inline std::string escapeJsonString(const std::string& input) {
    std::string clean = sanitizeModifiedUtf8(input);
    std::string out;
    out.reserve(clean.size() + 8);
    for (unsigned char c : clean) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

inline jstring newSafeStringUTF(JNIEnv* env, const std::string& s) {
    std::string clean = sanitizeModifiedUtf8(s);
    return env->NewStringUTF(clean.c_str());
}

}

#endif
