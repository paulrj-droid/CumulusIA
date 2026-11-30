# ============================================================================
# 🎵 (30-nov-2026) CODIFICADOR MP3 (LAME 3.100) → libcumulus_lame.so
#    Se usa para UNIR CANCIONES en un solo MP3. LAME tiene licencia LGPL (permite uso comercial):
#    por eso va en su PROPIA librería, separada del resto de la app.
#    Se baja sola al compilar (como llama.cpp). Si no se puede bajar, la app se arma igual
#    y las canciones se unen en M4A (la app avisa).
#    Código fuente de LAME: https://lame.sourceforge.io
# ============================================================================
set(LAME_VER "3.100")
set(LAME_SHA256 "ddfe36cab873794038ae2c1210557ad34857a4b6bdc515785d1da9e175b1da1e")
set(LAME_DIR "${CMAKE_BINARY_DIR}/lame-${LAME_VER}")
set(LAME_TGZ "${CMAKE_BINARY_DIR}/lame-${LAME_VER}.tar.gz")

if (NOT EXISTS "${LAME_DIR}/libmp3lame/lame.c")
    foreach (LAME_URL IN ITEMS
            "https://downloads.sourceforge.net/project/lame/lame/${LAME_VER}/lame-${LAME_VER}.tar.gz"
            "https://deb.debian.org/debian/pool/main/l/lame/lame_${LAME_VER}.orig.tar.gz")
        if (NOT EXISTS "${LAME_DIR}/libmp3lame/lame.c")
            message(STATUS "LAME: bajando ${LAME_URL}")
            file(DOWNLOAD "${LAME_URL}" "${LAME_TGZ}" STATUS LAME_ST TIMEOUT 120)
            list(GET LAME_ST 0 LAME_CODE)
            if (LAME_CODE EQUAL 0 AND EXISTS "${LAME_TGZ}")
                file(SHA256 "${LAME_TGZ}" LAME_GOT)
                if (LAME_GOT STREQUAL LAME_SHA256)
                    file(ARCHIVE_EXTRACT INPUT "${LAME_TGZ}" DESTINATION "${CMAKE_BINARY_DIR}")
                else ()
                    message(WARNING "LAME: el archivo bajado no coincide (sha256 ${LAME_GOT}); pruebo otra dirección")
                endif ()
            else ()
                message(WARNING "LAME: no se pudo bajar (${LAME_ST})")
            endif ()
            file(REMOVE "${LAME_TGZ}")
        endif ()
    endforeach ()
endif ()

if (EXISTS "${LAME_DIR}/libmp3lame/lame.c")
    file(GLOB LAME_SOURCES "${LAME_DIR}/libmp3lame/*.c")
    add_library(cumulus_lame SHARED ${LAME_SOURCES} "${CMAKE_CURRENT_LIST_DIR}/lame-jni.c")
    target_include_directories(cumulus_lame PRIVATE "${LAME_DIR}/include" "${LAME_DIR}/libmp3lame")
    # (sin el «configure» de LAME: lo justo para Android)
    target_compile_definitions(cumulus_lame PRIVATE
            STDC_HEADERS HAVE_STDINT_H HAVE_LIMITS_H HAVE_ERRNO_H HAVE_FCNTL_H
            ieee754_float32_t=float)
    target_compile_options(cumulus_lame PRIVATE -O3 -w)
    # 📏 Páginas de 16 KB (Google Play, Android 15+), igual que el motor de la app
    target_link_options(cumulus_lame PRIVATE "-Wl,-z,max-page-size=16384")
    target_link_libraries(cumulus_lame m)
    message(STATUS "LAME ${LAME_VER}: MP3 activado (libcumulus_lame.so)")
else ()
    message(WARNING "LAME no está disponible: la app se arma sin MP3 (las canciones se unen en M4A)")
endif ()
