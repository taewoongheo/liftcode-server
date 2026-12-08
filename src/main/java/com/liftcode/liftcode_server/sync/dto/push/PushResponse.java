package com.liftcode.liftcode_server.sync.dto.push;

import java.util.List;

public record PushResponse(
        List<PushResult> results) {}
