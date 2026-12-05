package com.technova;

import org.springframework.data.jpa.repository.JpaRepository;

public interface StoredImageRepo extends JpaRepository<StoredImage, String> {
}
