/*
 * Copyright 2026 Google LLC
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *
 *     * Redistributions of source code must retain the above copyright
 * notice, this list of conditions and the following disclaimer.
 *     * Redistributions in binary form must reproduce the above
 * copyright notice, this list of conditions and the following disclaimer
 * in the documentation and/or other materials provided with the
 * distribution.
 *     * Neither the name of Google LLC nor the names of its
 * contributors may be used to endorse or promote products derived from
 * this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
 * "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
 * LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
 * A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
 * OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
 * LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
 * DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
 * THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
 * OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package com.google.api.gax.resumableupload;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.protobuf.ByteString;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ResumableUploadClientTest {

  private static final String UPLOAD_URL = "https://storage.googleapis.com/upload/session/12345";

  @Test
  void session_normalizesInvalidChunkGranularityToDefault() {
    assertThat(ResumableUploadSession.create(UPLOAD_URL).getChunkGranularity()).isEqualTo(1L);
    assertThat(ResumableUploadSession.create(UPLOAD_URL, 0).getChunkGranularity()).isEqualTo(1L);
    assertThat(ResumableUploadSession.create(UPLOAD_URL, -100L).getChunkGranularity())
        .isEqualTo(1L);
    assertThat(ResumableUploadSession.create(UPLOAD_URL, 256 * 1024L).getChunkGranularity())
        .isEqualTo(256 * 1024L);
  }

  @Test
  void chunkUploadRequest_enforcesProtocolInvariants() {
    // Valid: offset >= 0, totalLength == -1 (streaming/unknown) or >= 0 (known)
    ChunkUploadRequest streamingRequest =
        ChunkUploadRequest.create(UPLOAD_URL, ByteString.copyFromUtf8("data"), 0, -1, false);
    assertThat(streamingRequest.getTotalLength()).isEqualTo(-1);
    assertThat(streamingRequest.isFinal()).isFalse();

    ChunkUploadRequest requestFromBuilder =
        streamingRequest.toBuilder().setOffset(100L).setTotalLength(200L).setFinal(true).build();
    assertThat(requestFromBuilder.getOffset()).isEqualTo(100L);
    assertThat(requestFromBuilder.getTotalLength()).isEqualTo(200L);
    assertThat(requestFromBuilder.isFinal()).isTrue();

    // Invalid: negative offset
    assertThrows(
        IllegalArgumentException.class,
        () -> ChunkUploadRequest.create(UPLOAD_URL, ByteString.EMPTY, -1, 100, false));

    // Invalid: totalLength < -1
    assertThrows(
        IllegalArgumentException.class,
        () -> ChunkUploadRequest.create(UPLOAD_URL, ByteString.EMPTY, 0, -2, false));

    // Invalid: offset > totalLength when totalLength >= 0
    assertThrows(
        IllegalArgumentException.class,
        () -> ChunkUploadRequest.create(UPLOAD_URL, ByteString.EMPTY, 200, 100, false));
  }

  @Test
  void queryStatusRequest_enforcesTotalLengthInvariants() {
    QueryStatusRequest streamingRequest = QueryStatusRequest.create(UPLOAD_URL, -1L);
    assertThat(streamingRequest.getTotalLength()).isEqualTo(-1L);
    assertThat(streamingRequest.getUploadUrl()).isEqualTo(UPLOAD_URL);

    QueryStatusRequest knownLengthRequest = QueryStatusRequest.create(UPLOAD_URL, 5000L);
    assertThat(knownLengthRequest.getTotalLength()).isEqualTo(5000L);

    assertThrows(IllegalArgumentException.class, () -> QueryStatusRequest.create(UPLOAD_URL, -2L));
  }

  @Test
  void chunkAndStatusResponse_enforcesCommittedOffsetInvariants() {
    assertThrows(
        IllegalArgumentException.class, () -> ChunkUploadResponse.create(-1L, false, null));
    assertThrows(IllegalArgumentException.class, () -> QueryStatusResponse.create(-1L));
    assertThrows(
        IllegalArgumentException.class, () -> QueryStatusResponse.create(-1L, false, null));

    ChunkUploadResponse completed = ChunkUploadResponse.create(1024L, true, "{\"status\":\"ok\"}");
    assertThat(completed.isComplete()).isTrue();
    assertThat(completed.getResponseBody()).isEqualTo("{\"status\":\"ok\"}");

    QueryStatusResponse statusOngoing = QueryStatusResponse.create(512L);
    assertThat(statusOngoing.getCommittedOffset()).isEqualTo(512L);
    assertThat(statusOngoing.isComplete()).isFalse();
    assertThat(statusOngoing.getResponseBody()).isNull();

    QueryStatusResponse statusFinalized =
        QueryStatusResponse.create(1024L, true, "{\"status\":\"ok\"}");
    assertThat(statusFinalized.getCommittedOffset()).isEqualTo(1024L);
    assertThat(statusFinalized.isComplete()).isTrue();
    assertThat(statusFinalized.getResponseBody()).isEqualTo("{\"status\":\"ok\"}");
  }

  @Test
  void startUploadRequest_guaranteesImmutabilityAndBuilderSupport() {
    assertThat(StartUploadRequest.create("/v1/upload").getJsonPayload()).isNull();

    Map<String, List<String>> mutableParams = new HashMap<>();
    List<String> mutableList = new ArrayList<>();
    mutableList.add("value1");
    mutableParams.put("key1", mutableList);

    StartUploadRequest request = StartUploadRequest.create("/v1/upload", "{}", mutableParams);

    // Mutate source map and list after construction
    mutableParams.put("key2", Collections.singletonList("value2"));
    mutableList.add("value2");

    assertThat(request.getQueryParams()).hasSize(1);
    assertThat(request.getQueryParams().get("key1")).containsExactly("value1");
    assertThrows(
        UnsupportedOperationException.class,
        () -> request.getQueryParams().put("key3", Collections.singletonList("value3")));

    StartUploadRequest mutatedFromBuilder =
        request.toBuilder().setPath("/v2/upload").setJsonPayload("{\"updated\":true}").build();
    assertThat(mutatedFromBuilder.getPath()).isEqualTo("/v2/upload");
    assertThat(mutatedFromBuilder.getJsonPayload()).isEqualTo("{\"updated\":true}");
    assertThat(mutatedFromBuilder.getQueryParams()).hasSize(1);
  }
}
