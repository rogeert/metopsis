package com.metopsis.properties.mapped;

import com.metopsis.properties.config.annotation.Configurable;
import com.metopsis.properties.config.annotation.ConfigurationProperties;
import com.metopsis.properties.config.annotation.PropertyValue;
import lombok.Data;

import java.nio.file.Path;

@Configurable
@ConfigurationProperties(prefix = "input.videos")
@Data
public class VideoFiles {

    @PropertyValue("input.videos.large-video-file")
    private Path largeVideoFile;

}
